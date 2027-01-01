package com.edde746.plezy.shared

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.view.Display
import android.view.WindowManager
import androidx.annotation.RequiresApi

class FrameRateManager(
  private val activity: Activity,
  private val handler: Handler,
  private val log: (String) -> Unit = { message -> PlayerDebugLog.d(TAG) { message } }
) {
  companion object {
    private const val TAG = "FrameRateManager"
    private const val DISPLAY_SETTLE_MS = 2000L
    private const val WATCHDOG_MARGIN_MS = 3000L

    // A mode switch drops the HDMI link, and its audio can return later than
    // the picture: a Fire TV Cube behind an AV receiver had its audio back
    // 3.1 s after the switch, 1.1 s after the display settled. An AudioTrack
    // opened in that gap fails for every passthrough format, and mpv then
    // decodes to PCM for the whole file. Caps the extra wait for a sink that
    // never comes back.
    private const val HDMI_AUDIO_RETURN_TIMEOUT_MS = 5000L

    // How long to let the HDR-exit commit land before restoring the refresh
    // rate. Restoring while the display is still signaling HDR folds the
    // HDR-exit and the mode change into one HDMI renegotiation, which some
    // sink chains take 8-30 s to complete (#2172); sequenced, the HDR
    // infoframe clear is free and the SDR mode switch takes ~1 s. The
    // player's surface teardown commits the HDR exit within ~50 ms of
    // dispose, so 400 ms covers it with margin even on a busy main thread.
    private const val HDR_EXIT_SETTLE_MS = 400L
  }

  private var currentVideoFps: Float = 0f
  private var currentVideoWidth: Int = 0
  private var currentVideoHeight: Int = 0
  private var currentMatchResolution: Boolean = false
  private var displayListener: DisplayManager.DisplayListener? = null
  private var pendingSettleRunnable: Runnable? = null
  private var watchdogRunnable: Runnable? = null
  private var hdmiAudioReceiver: BroadcastReceiver? = null

  // Last ACTION_HDMI_AUDIO_PLUG state seen during the pending switch.
  private var hdmiAudioPlugged = false

  // Set once the display has settled and only HDMI audio is outstanding.
  private var completeOnHdmiAudio: (() -> Unit)? = null
  private var pendingCompletion: ((switched: Boolean) -> Unit)? = null

  // Owns the deferred HDR-exit restore. Deliberately NOT the shared player
  // [handler]: core dispose clears that one wholesale, and the restore must
  // survive player disposal or the display stays at the content rate.
  private val restoreHandler = Handler(android.os.Looper.getMainLooper())
  private var pendingRestoreRunnable: Runnable? = null

  private fun getDisplayManager(): DisplayManager = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

  // Request a display mode switch for the video's frame rate and/or, with
  // [matchResolution], its native resolution. Invokes [onComplete] once, either:
  // - immediately with `switched=false` when no switch is needed (no usable
  //   fps/resolution target, no matching mode, or already matching); or
  // - after our display reports the requested mode (other display changes are
  //   ignored) + [DISPLAY_SETTLE_MS] + the caller's [extraDelayMs], and, if
  //   the switch unplugged HDMI audio, once that is back or
  //   [HDMI_AUDIO_RETURN_TIMEOUT_MS] has passed, with `switched=true`; or
  // - via a watchdog if that event never arrives, so the caller doesn't hang.
  //
  // fps <= 0 with [matchResolution] requests a resolution-only switch that
  // keeps the refresh rate as close to the current one as possible.
  //
  // The caller is responsible for pausing playback before calling and resuming
  // it after [onComplete] fires.
  fun setVideoFrameRate(
    fps: Float,
    videoDurationMs: Long,
    extraDelayMs: Long,
    videoWidth: Int = 0,
    videoHeight: Int = 0,
    matchResolution: Boolean = false,
    onComplete: (switched: Boolean) -> Unit
  ) {
    // A new session's switch must not be clobbered by a still-pending
    // deferred restore from the previous session's teardown.
    cancelPendingRestore()
    currentVideoFps = fps
    currentVideoWidth = videoWidth
    currentVideoHeight = videoHeight
    currentMatchResolution = matchResolution
    val hasResolutionTarget = matchResolution && videoWidth > 0 && videoHeight > 0
    if (fps <= 0f && !hasResolutionTarget) {
      PlayerDebugLog.d(TAG) { "setVideoFrameRate: no usable target (fps=$fps, video=${videoWidth}x$videoHeight), skipping" }
      onComplete(false)
      return
    }

    log(
      "request fps=$fps, duration=${videoDurationMs}ms, extraDelayMs=$extraDelayMs, " +
        "video=${videoWidth}x$videoHeight, matchResolution=$matchResolution, " +
        "API=${Build.VERSION.SDK_INT}, currentMode=${currentModeDescription()}"
    )

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      setDisplayMode(fps, extraDelayMs, onComplete)
    } else {
      onComplete(false)
    }
  }

  // [hdrActive]: the session was outputting HDR. The restore is then deferred
  // by [HDR_EXIT_SETTLE_MS] so the caller's surface teardown can commit the
  // HDR exit first — see [HDR_EXIT_SETTLE_MS] for why stacking them is slow.
  fun clearVideoFrameRate(hdrActive: Boolean = false) {
    PlayerDebugLog.d(TAG) { "clearVideoFrameRate(hdrActive=$hdrActive)" }
    currentVideoFps = 0f
    // Resolve any pending setVideoFrameRate future as "not switched" so
    // the Dart caller's await doesn't hang on player dispose.
    firePendingCompletion("clear", switched = false)
    cancelPendingRestore()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
    // Nothing to restore when no preferred mode was ever applied.
    if ((activity.window?.attributes?.preferredDisplayModeId ?: 0) == 0) return
    if (hdrActive) {
      val restore = Runnable {
        pendingRestoreRunnable = null
        // PlayerDebugLog, not [log]: this fires after core dispose, when the
        // Flutter-channel logger is already gone.
        PlayerDebugLog.d(TAG) { "restoring default display mode after HDR exit" }
        restorePreferredDisplayMode()
      }
      pendingRestoreRunnable = restore
      restoreHandler.postDelayed(restore, HDR_EXIT_SETTLE_MS)
    } else {
      restorePreferredDisplayMode()
    }
  }

  private fun restorePreferredDisplayMode() {
    // preferredDisplayModeId persists on the window; restore the default.
    val window = activity.window ?: return
    val attrs = window.attributes ?: return
    // PlayerDebugLog, not [log]: reached after core dispose, when the Flutter-channel
    // logger is gone. The window attribute is what this restores; the
    // display lands on its default mode asynchronously, so the second line
    // names the mode still active at the point of the request.
    PlayerDebugLog.d(TAG) {
      "restorePreferredDisplayMode: preferredDisplayModeId=${attrs.preferredDisplayModeId} -> 0, " +
        "before currentMode=${currentModeDescription()}"
    }
    attrs.preferredDisplayModeId = 0
    window.attributes = attrs
    PlayerDebugLog.d(TAG) { "restorePreferredDisplayMode: applied, after currentMode=${currentModeDescription()}" }
  }

  private fun cancelPendingRestore() {
    pendingRestoreRunnable?.let { restoreHandler.removeCallbacks(it) }
    pendingRestoreRunnable = null
  }

  // Release pending callbacks/listener without restoring the display mode.
  // Used by player-core dispose paths so a backend handoff (e.g. ExoPlayer→MPV
  // audio fallback) doesn't clobber the just-applied refresh-rate switch —
  // window-scoped preferredDisplayModeId persists across the SurfaceView swap,
  // letting MPV inherit the rate without a second HDMI renegotiation.
  fun releasePending() {
    PlayerDebugLog.d(TAG) { "releasePending" }
    currentVideoFps = 0f
    firePendingCompletion("release", switched = false)
  }

  private fun cancelPendingCallbacks() {
    pendingSettleRunnable?.let { handler.removeCallbacks(it) }
    watchdogRunnable?.let { handler.removeCallbacks(it) }
    pendingSettleRunnable = null
    watchdogRunnable = null
  }

  /**
   * Tracks HDMI audio from before the mode request, since the link can drop
   * before the display reports its new mode. The broadcast is sticky, so
   * registering also returns the current state. Without HDMI audio at that
   * point (a phone, a display with no audio) there is nothing to wait for
   * and no receiver stays registered.
   */
  private fun watchHdmiAudio() {
    val receiver = object : BroadcastReceiver() {
      override fun onReceive(context: Context, intent: Intent) {
        val plugged = isHdmiAudioPlugged(intent)
        if (plugged == hdmiAudioPlugged) return
        hdmiAudioPlugged = plugged
        log("HDMI audio ${if (plugged) "plugged" else "unplugged"}")
        if (plugged) completeOnHdmiAudio?.invoke()
      }
    }
    // Only the system can send this action, so no exported flag is needed.
    val sticky = activity.registerReceiver(receiver, IntentFilter(AudioManager.ACTION_HDMI_AUDIO_PLUG), null, handler)
    hdmiAudioReceiver = receiver
    hdmiAudioPlugged = isHdmiAudioPlugged(sticky)
    if (!hdmiAudioPlugged) unwatchHdmiAudio()
  }

  private fun isHdmiAudioPlugged(intent: Intent?): Boolean = intent?.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 0) == 1

  private fun unwatchHdmiAudio() {
    completeOnHdmiAudio = null
    hdmiAudioReceiver?.let { activity.unregisterReceiver(it) }
    hdmiAudioReceiver = null
  }

  /** Runs [complete] now, or once HDMI audio is back if the switch unplugged it. */
  private fun whenHdmiAudioIsBack(complete: (reason: String) -> Unit) {
    if (hdmiAudioReceiver == null || hdmiAudioPlugged) {
      complete("display settled")
      return
    }
    log("display settled, waiting for HDMI audio")
    completeOnHdmiAudio = { complete("HDMI audio returned") }
    val timeout = Runnable { complete("HDMI audio timeout") }
    pendingSettleRunnable = timeout
    handler.postDelayed(timeout, HDMI_AUDIO_RETURN_TIMEOUT_MS)
  }

  private fun firePendingCompletion(reason: String, switched: Boolean) {
    cancelPendingCallbacks()
    unwatchHdmiAudio()
    displayListener?.let {
      getDisplayManager().unregisterDisplayListener(it)
      displayListener = null
    }
    val cb = pendingCompletion ?: return
    pendingCompletion = null
    log("complete reason=$reason, switched=$switched, currentMode=${currentModeDescription()}")
    cb(switched)
  }

  private fun registerDisplayListener(
    fps: Float,
    targetModeId: Int,
    startModeId: Int,
    extraDelayMs: Long,
    onComplete: (switched: Boolean) -> Unit
  ) {
    // Resolve any previous pending op before starting a new one.
    firePendingCompletion("superseded", switched = false)
    pendingCompletion = onComplete
    watchHdmiAudio()

    displayListener = object : DisplayManager.DisplayListener {
      override fun onDisplayAdded(displayId: Int) = Unit
      override fun onDisplayRemoved(displayId: Int) = Unit
      override fun onDisplayChanged(displayId: Int) {
        // onDisplayChanged fires for any property of any logical display:
        // the previous title's deferred HDR-exit restore, the TV's own HDR
        // entry, a display state change, rotation, a secondary display. Only
        // our display landing on the requested mode starts the settle clock;
        // everything else keeps the listener armed.
        if (displayId != (currentDisplay()?.displayId ?: Display.DEFAULT_DISPLAY)) return
        if (!currentMatchesRequest(fps, targetModeId, startModeId)) {
          log("ignoring unrelated display change, currentMode=${currentModeDescription()}")
          return
        }
        // Unregister now so a chatty display (several events during HDMI
        // renegotiation) doesn't queue multiple settle callbacks, and let the
        // settle own the completion instead of a watchdog that would fire
        // first after a late event.
        getDisplayManager().unregisterDisplayListener(this)
        displayListener = null
        cancelPendingCallbacks()

        val settle = Runnable {
          whenHdmiAudioIsBack { reason ->
            firePendingCompletion(reason, switched = currentMatchesRequest(fps, targetModeId, startModeId))
          }
        }
        pendingSettleRunnable = settle
        handler.postDelayed(settle, DISPLAY_SETTLE_MS + extraDelayMs)
      }
    }
    getDisplayManager().registerDisplayListener(displayListener, handler)

    // Watchdog: if the TV never signals a display change (silently ignoring
    // the mode request), still complete after a bounded wait so the caller
    // doesn't hang.
    val watchdog = Runnable { firePendingCompletion("watchdog", switched = currentMatchesRequest(fps, targetModeId, startModeId)) }
    watchdogRunnable = watchdog
    handler.postDelayed(watchdog, DISPLAY_SETTLE_MS + extraDelayMs + WATCHDOG_MARGIN_MS)
  }

  // Whether the display left the mode the request started from and landed on
  // the requested one: the exact target, or — for a rate request — any mode
  // whose refresh presents [fps] (a TV may pick a different-but-equivalent
  // mode). The start mode is never a match even when its rate is a multiple
  // of [fps]: the request exists because a better mode was selected over it.
  // A resolution-only request (fps <= 0) only counts the exact target.
  private fun currentMatchesRequest(fps: Float, targetModeId: Int, startModeId: Int): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
    val current = currentDisplayMode() ?: return false
    if (current.modeId == startModeId) return false
    if (current.modeId == targetModeId) return true
    return DisplayModeSelector.matchRefreshRate(current.refreshRate, fps) != null
  }

  private fun currentModeDescription(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
    describeMode(currentDisplayMode())
  } else {
    "unavailable"
  }

  /**
   * The display's current mode and every mode it exposes, for the session
   * log. [setDisplayMode] logs the same list, but only when the user matches
   * frame rates; a report from a user who does not still needs to show what
   * the panel offered (#2255).
   */
  fun describeDisplay(): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return "modes unavailable"
    val display = currentDisplay() ?: return "display unavailable"
    val supported = display.supportedModes ?: return "current=${describeMode(display.mode)} modes unavailable"
    return "current=${describeMode(display.mode)} supported=${describeSupportedModes(supported)}"
  }

  @RequiresApi(Build.VERSION_CODES.M)
  private fun currentDisplay(): Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
    activity.display
  } else {
    @Suppress("DEPRECATION")
    (activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
  }

  @RequiresApi(Build.VERSION_CODES.M)
  private fun currentDisplayMode(): Display.Mode? = currentDisplay()?.mode

  @RequiresApi(Build.VERSION_CODES.M)
  private fun describeMode(mode: Display.Mode?): String {
    if (mode == null) return "unknown"
    return "#${mode.modeId} ${mode.physicalWidth}x${mode.physicalHeight}@${mode.refreshRate}Hz"
  }

  @RequiresApi(Build.VERSION_CODES.M)
  private fun describeSupportedModes(modes: Array<Display.Mode>): String = modes.joinToString(prefix = "[", postfix = "]") { describeMode(it) }

  @RequiresApi(Build.VERSION_CODES.M)
  private fun Display.Mode.toModeInfo(): DisplayModeSelector.ModeInfo = DisplayModeSelector.ModeInfo(modeId, physicalWidth, physicalHeight, refreshRate)

  @RequiresApi(Build.VERSION_CODES.M)
  private fun setDisplayMode(fps: Float, extraDelayMs: Long, onComplete: (switched: Boolean) -> Unit) {
    log("setDisplayMode fps=$fps, matchResolution=$currentMatchResolution")
    val display = currentDisplay()
    if (display == null) {
      log("display unavailable")
      onComplete(false)
      return
    }

    val supportedModes = display.supportedModes
    if (supportedModes == null) {
      log("supported display modes unavailable")
      onComplete(false)
      return
    }
    val currentMode = display.mode
    log("supported modes=${describeSupportedModes(supportedModes)}")

    val selection = DisplayModeSelector.findBestMode(
      fps,
      currentMode.toModeInfo(),
      supportedModes.map { it.toModeInfo() },
      currentVideoWidth,
      currentVideoHeight,
      currentMatchResolution
    )
    if (selection == null) {
      // A panel that exposes no clean multiple of the content rate (a 60/50/30
      // Hz-only set for 23.976 fps) is the usual reason; name it so a report
      // separates "never asked" from "nothing to ask for".
      val cleanMultiple = supportedModes.any { DisplayModeSelector.matchRefreshRate(it.refreshRate, fps) != null }
      val lowestRate = supportedModes.minOfOrNull { it.refreshRate }
      log(
        "no matching display mode for ${fps}fps at ${currentMode.physicalWidth}x${currentMode.physicalHeight} " +
          "(video=${currentVideoWidth}x$currentVideoHeight, matchResolution=$currentMatchResolution)" +
          (if (cleanMultiple) "" else "; no exposed mode is a clean multiple of ${fps}fps") +
          " (lowest exposed rate=${lowestRate}Hz)"
      )
      onComplete(false)
      return
    }

    val modeToUse = supportedModes.firstOrNull { it.modeId == selection.mode.modeId }
    if (modeToUse == null) {
      log("selected mode #${selection.mode.modeId} disappeared from supported modes")
      onComplete(false)
      return
    }
    val window = activity.window
    if (modeToUse.modeId == currentMode.modeId) {
      // Nothing to switch, but the choice still has to be pinned: without an
      // app request the platform's own policy (idle timer, brightness zones,
      // thermal) is free to leave this mode mid-playback, and on a panel
      // whose modes switch seamlessly it does — 120 Hz for 23.976 fps came
      // and went on a Pixel 7 Pro, dragging the vo's release grid along
      // (#2361). clearVideoFrameRate restores the default, as after a switch.
      if (window != null && window.attributes.preferredDisplayModeId != modeToUse.modeId) {
        log("current mode already matches ${fps}fps (${selection.reason}), pinning it")
        window.attributes = window.attributes.apply { preferredDisplayModeId = modeToUse.modeId }
      } else {
        log("current mode already matches ${fps}fps (${selection.reason}), no switch needed")
      }
      onComplete(false)
      return
    }

    log("switching to ${describeMode(modeToUse)} for ${fps}fps (${selection.reason})")
    if (window == null) {
      log("window unavailable")
      onComplete(false)
      return
    }
    registerDisplayListener(fps, modeToUse.modeId, currentMode.modeId, extraDelayMs, onComplete)
    window.attributes = window.attributes.apply { preferredDisplayModeId = modeToUse.modeId }
  }
}
