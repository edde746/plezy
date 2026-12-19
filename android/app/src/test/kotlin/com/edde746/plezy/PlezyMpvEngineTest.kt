package com.edde746.plezy

import android.app.Application
import android.content.Context
import dev.edde746.mpv.engine.MpvUserConfig
import dev.edde746.mpv.engine.android.MpvEngineEvents
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlezyMpvEngineTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun aLoadsStartRecordsThePlaybackBeforeMpvOpensTheFile() {
        val diagnostics = PlaybackDiagnostics(context, PlaybackDiagnostics.PLAYER_MPV)
        diagnostics.released()
        awaitStored("player_disposed")
        var loads = 0
        val events = PlezyMpvEngine.diagnosed(object : MpvEngineEvents {
            override fun onLoad() {
                loads++
            }
        }, diagnostics)

        // A crash now, before mpv's file-loaded, must leave the exit report the playing player.
        events.onLoad()

        awaitStored("player")
        assertEquals(PlaybackDiagnostics.PLAYER_MPV, PlaybackDiagnostics.read(context)["player"])
        assertEquals(1, loads, "the app's own onLoad still runs")
    }

    @Test
    fun androidTvEnablesWindowSubtitleScalingByDefault() {
        assertEquals(
            mapOf("sub-scale-with-window" to "yes"),
            PlezyMpvEngine.startupExtraOptions(tv = true, userConfig = MpvUserConfig.EMPTY, extraOptions = emptyMap()),
        )
    }

    @Test
    fun phonesAndTabletsKeepEngineSubtitleScaling() {
        assertEquals(
            emptyMap(),
            PlezyMpvEngine.startupExtraOptions(tv = false, userConfig = MpvUserConfig.EMPTY, extraOptions = emptyMap()),
        )
    }

    @Test
    fun userMpvConfOverridesAndroidTvSubtitleScaling() {
        val config = MpvUserConfig.of("sub-scale-with-window=no", emptyMap())
        assertEquals(
            emptyMap(),
            PlezyMpvEngine.startupExtraOptions(tv = true, userConfig = config, extraOptions = emptyMap()),
        )
    }

    @Test
    fun explicitExtraOptionsWinOverAndroidTvDefault() {
        val extra = mapOf("sub-scale-with-window" to "no", "foo" to "bar")
        assertEquals(
            extra,
            PlezyMpvEngine.startupExtraOptions(tv = true, userConfig = MpvUserConfig.EMPTY, extraOptions = extra),
        )
    }

    /** The diagnostics write on a thread of their own: waits, at most 5 s, for the stored UI state to be [uiState]. */
    private fun awaitStored(uiState: String) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (PlaybackDiagnostics.read(context)["uiState"] != uiState && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals(uiState, PlaybackDiagnostics.read(context)["uiState"])
    }
}
