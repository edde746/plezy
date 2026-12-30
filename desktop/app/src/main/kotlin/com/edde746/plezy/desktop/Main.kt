package com.edde746.plezy.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.app.BundledText
import com.edde746.plezy.app.PlatformDownloads
import com.edde746.plezy.app.PlatformPlayback
import com.edde746.plezy.app.RootSession
import com.edde746.plezy.app.Startup
import com.edde746.plezy.cast.JmdnsCastDiscovery
import com.edde746.plezy.crash.RssPolicy
import com.edde746.plezy.crash.RssWatchdog
import com.edde746.plezy.crash.StartupFailedException
import com.edde746.plezy.crash.crashReports
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.desktop.discord.DesktopDiscordPresence
import com.edde746.plezy.desktop.linux.LinuxAccessibility
import com.edde746.plezy.desktop.linux.LinuxJoysticks
import com.edde746.plezy.desktop.linux.LinuxPlaybackOutput
import com.edde746.plezy.desktop.linux.PipeWirePassthrough
import com.edde746.plezy.desktop.players.DesktopPlayerApps
import com.edde746.plezy.desktop.players.DesktopSystem
import com.edde746.plezy.desktop.updates.desktopUpdates
import com.edde746.plezy.desktop.windows.SdlGamepads
import com.edde746.plezy.desktop.windows.SdlLibrary
import com.edde746.plezy.desktop.windows.WindowsAccessibility
import com.edde746.plezy.desktop.windows.WindowsDisplayMatching
import com.edde746.plezy.desktop.windows.WindowsWindowPlacement
import com.edde746.plezy.desktop.windows.XInputGamepads
import com.edde746.plezy.image.ArtworkDevice
import com.edde746.plezy.input.InputProfile
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.playback.mpv.MpvStartup
import com.edde746.plezy.playback.output.PlaybackOutputHost
import com.edde746.plezy.playback.players.ExternalPlayerLauncher
import com.edde746.plezy.presentation.player.BuildDiscordConfig
import com.edde746.plezy.presentation.player.DiscordPresenceHost
import com.edde746.plezy.presentation.player.MediaControlsHost
import com.edde746.plezy.presentation.player.PlayerConfig
import com.edde746.plezy.presentation.player.residentMemoryBytes
import com.edde746.plezy.presentation.settings.DeviceFeatures
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.settings.HdrToneMapping
import com.edde746.plezy.strings.T
import com.edde746.plezy.supporter.SupporterPlatform
import com.edde746.plezy.ui.app.PlezyApp
import com.edde746.plezy.ui.app.PlezyPlatform
import com.edde746.plezy.ui.app.PlezyRoot
import com.edde746.plezy.ui.app.SaveResult
import com.edde746.plezy.ui.app.StartingScreen
import com.edde746.plezy.ui.app.StartupFailureScreen
import com.edde746.plezy.ui.app.framePalette
import com.edde746.plezy.ui.app.shownAppearance
import com.edde746.plezy.ui.crash.SentryReports
import com.edde746.plezy.ui.image.ImageMemory
import com.edde746.plezy.ui.player.LocalHiddenPointerIcon
import com.edde746.plezy.ui.components.LocalDesktopClock24
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.composedcomp.DirectCompositionCloseReason
import dev.composedcomp.Win32PointerIcons
import dev.composedcomp.WindowPlacementMode
import dev.edde746.desktop.DesktopNetwork
import dev.edde746.desktop.DialogParent
import dev.edde746.desktop.DisplayAwake
import dev.edde746.desktop.SingleInstance
import dev.edde746.desktop.linux.LinuxDisplayAwake
import dev.edde746.desktop.linux.LinuxMediaControls
import dev.edde746.desktop.windows.WindowsDisplayAwake
import dev.edde746.desktop.windows.WindowsMediaControls
import dev.edde746.mpv.engine.AudioPlayer
import dev.edde746.mpv.engine.BundledShaders
import dev.edde746.mpv.engine.PlayerEngine
import dev.edde746.mpv.engine.ShaderDirectories
import dev.edde746.mpv.engine.ShaderRenderer
import dev.edde746.mpv.engine.SubtitleFonts
import dev.edde746.mpv.engine.jvm.MpvPlayerEngine
import dev.edde746.mpv.engine.jvm.MpvVideoSurface
import dev.edde746.mpv.engine.jvm.ReleaseOutcome
import dev.edde746.mpv.engine.jvm.WaylandSession
import dev.edde746.mpv.engine.jvm.desktopAudioPlayer
import io.sentry.Sentry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import sun.misc.Signal
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.system.exitProcess
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val isWindows = System.getProperty("os.name").startsWith("Windows")
private val isLinux = System.getProperty("os.name").startsWith("Linux")

/**
 * The smallest content area, in dp, the window takes (a test launch's window size included; less only on a smaller
 * screen's work area): every screen is laid out for it as for the default 1280x720.
 */
internal val MinimumWindowSize = 640 to 480

/**
 * The UI thread (`Dispatchers.Main`: the window's, compose-dcomp's), as an executor: what is handed to it before the
 * window exists runs once the window does.
 */
internal val uiThread: Executor = Dispatchers.Main.asExecutor()

/**
 * The desktop app (Windows; Linux as a native Wayland client) in one window ([AppWindow]), with mpv's video under the
 * Compose layer behind the player route: the product ([PlezyRoot]). See [Cli] for its options.
 */
fun main(args: Array<String>) {
    val cli = try {
        Cli.parse(args)
    } catch (e: Cli.Error) {
        System.err.println("plezy: ${e.message}\n\n${Cli.USAGE}")
        exitProcess(2)
    }
    runApp(cli, test = null)
}

/**
 * Runs the app with [cli]'s options: the product, or what [test] asks for instead (the harness launcher's, in
 * desktop/app/src/harness: a session of its own such as a dev session's app ([PlezyApp]), a device of its own, the
 * test report). The window runs on this thread, which becomes the UI thread, while another starts the core; returns
 * once the window has closed, and the process ends there unless the app's own close ends it ([DesktopApp.close]).
 */
internal fun runApp(cli: Cli, test: TestLaunch?) {
    val session = test?.session
    // One app per data directory (SingleInstance): a later start, such as the one the OS makes for a plezy:// link
    // while Plezy runs, hands its link to the running app and exits, before it touches the database or starts the test
    // launch. A test session without a data directory has a database of its own in memory: any number run side by side.
    val instance = (test?.dataDir?.toAbsolutePath() ?: DatabaseFactory.defaultDirectory().takeUnless { session != null })?.let { directory ->
        try {
            SingleInstance.claim(directory, cli.link, appName = "Plezy", linkScheme = "plezy:", log = desktopLog) ?: exitProcess(0)
        } catch (e: IOException) {
            System.err.println("plezy: ${e.message}")
            exitProcess(1)
        }
    }
    // An abort() in native code (libmpv's failed assertions) reported as HotSpot reports a native crash (NativeCrashes).
    // SIGABRT's handler becomes the C library's strlen: called with the signal's number as its string, it faults on
    // that address on the aborting thread, and HotSpot reports faults, never SIGABRT, so no handler code of ours runs
    // inside the abort.
    if (isWindows || isLinux) NativeAborts.install(windows = isWindows)
    // The product's portable copy opens plezy:// links from now on (the packages register them themselves).
    if (session == null) Thread(LinkRegistration::register, "link-registration").apply { isDaemon = true }.start()
    // The system's languages, region and caption settings, before the window's title or the core reads them.
    Bootstrap.reportSystemInputs()
    val window = AppWindow(test)
    test?.start(window)
    // The product's start begins before the window shows, so the splash can name its steps.
    val startup = if (session != null) null else Startup(test?.slowStartMillis ?: 0)
    // Until DesktopApp takes it, closing the window ends the process at once: while the core starts under the splash or
    // after it failed to (the startup failure screen) there is no playback to end and nothing to save, so the start is
    // left wherever it got (the database's own journal keeps it whole).
    val startupClosed = AtomicBoolean(false)
    val startupExit = AtomicInteger(0)
    window.onClose = { reason ->
        test?.event("close", mapOf("starting" to true, "reason" to reason.toString()))
        test?.finish("ok")
        startupExit.set(reason.exitCode)
        startupClosed.set(true)
        window.close()
    }
    if (isLinux) closeOnSignals(window)
    // The splash ([StartingScreen], naming [startup]'s step; a test session's has none) in the system's light or dark
    // theme, until the app's is known.
    window.setContent {
        val palette = framePalette(null, FormFactor.DESKTOP, isSystemInDarkTheme())
        window.Frame(palette) {
            PlezyTheme(palette) { StartingScreen(startup?.state?.collectAsState()?.value?.status) }
        }
    }
    test?.mark("bootstrap")
    val version = DesktopApp::class.java.`package`?.implementationVersion ?: "dev"
    Thread({ startCore(cli, test, instance, startup, version, window) }, "bootstrap").start()
    val (width, height) = test?.windowSize ?: (1280 to 720)
    // Windows: where the last start left it (a test launch only when it asks).
    val placement = if (isWindows && (test == null || test.windowPlacement)) WindowsWindowPlacement.saved() else null
    try {
        window.run(width, height, placement)
    } catch (e: Exception) {
        // No window (no Wayland compositor, no Direct3D 12 device): no app.
        System.err.println("plezy: the window couldn't open: ${e.message}")
        e.printStackTrace()
        // Started from a menu, stderr is seen by no one. A test launch's report has the failure, and nobody to close a box.
        if (test == null) systemMessage(T.startup.failedTitle, windowFailedMessage(isLinux))
        exitProcess(1)
    }
    when {
        startupClosed.get() -> exitProcess(startupExit.get())
        // Ended without a close request (a WM_QUIT): the UI thread is gone, so the app's close can't run.
        !window.closing -> {
            System.err.println("plezy: the window ended without a close request")
            exitProcess(1)
        }
    }
}

/** Why the window couldn't open, for the platform's own need: a Wayland session on [linux], else Direct3D 12. */
internal fun windowFailedMessage(linux: Boolean): String = if (linux) T.startup.windowFailedLinux else T.startup.windowFailedWindows

/**
 * Builds the shared core, then [DesktopApp], which fills the window on the UI thread. A product start that fails shows
 * the startup failure screen in the window, whose Retry runs this again.
 */
private fun startCore(cli: Cli, test: TestLaunch?, instance: SingleInstance?, startup: Startup?, version: String, window: AppWindow) {
    val session = test?.session
    val boot = try {
        session?.boot(version) ?: Bootstrap.product(version, checkNotNull(startup), test?.dataDir)
    } catch (e: StartupFailedException) {
        System.err.println("plezy: start failed: ${e.record.headline}")
        val again = { Thread({ startCore(cli, test, instance, startup, version, window) }, "bootstrap").start() }
        // Saved data the start couldn't use is reset once the user confirms, and the start runs again as a first run.
        val reset: (suspend () -> Unit)? = if (session != null) null else ({
            Bootstrap.resetData(test?.dataDir)
            again()
        })
        uiThread.execute {
            window.setContent {
                // A test launch's report places the screen's controls, as the app's.
                CompositionLocalProvider(LocalLayoutProbe provides test?.layoutProbe) {
                    window.Frame(framePalette(null, FormFactor.DESKTOP, isSystemInDarkTheme())) {
                        PlezyTheme { StartupFailureScreen(e.record, { again() }, reset) }
                    }
                }
            }
        }
        return
    } catch (e: Exception) {
        // Without the core there is no app: the process ends with the error.
        System.err.println("plezy: the core couldn't start")
        e.printStackTrace()
        exitProcess(1)
    }
    test?.mark("bootstrapped")
    // Crash reports through Sentry's Java SDK while this device has them on: the product's to this build's endpoint, a
    // test session's to its own. They hold uncaught exceptions on any thread, and the exceptions the shared core's
    // coroutines survived. A crash in native code (libmpv) ends the JVM before any Java code runs: HotSpot's report of
    // it is sent on the next start ([NativeCrashes]), from the data directory's crash database (none for a test session
    // kept in memory).
    SentryReports.follow(session?.crashReports(boot) ?: boot.crashReports(Bootstrap.releaseChannel), boot.graph.scope) { configure ->
        Sentry.init { options -> configure(options) }
    }
    (test?.dataDir ?: DatabaseFactory.defaultDirectory().takeUnless { session != null })?.let { data ->
        val database = data.resolve(NativeCrashes.DATABASE)
        boot.graph.scope.launch(Dispatchers.IO) {
            NativeCrashes.collect(listOf(Path.of(System.getProperty("user.dir")), Path.of(System.getProperty("java.io.tmpdir"))), database)
            NativeCrashes.report(database, wait = 30.seconds)
        }
    }
    // Online or not, for the offline states and the downloads; the shared core hears it on the UI thread.
    // Each report is another network: heard online twice in a row, the computer moved without a gap. The one it starts on
    // has a name too, or the first move would only name it.
    var networks = 0
    uiThread.execute { boot.onNetworkChanged(online = true, metered = false, network = "0") }
    val network = DesktopNetwork({ online -> uiThread.execute { boot.onNetworkChanged(online, metered = false, network = "${++networks}") } }, desktopLog)
    network.start()

    // The product's root prepares the app holding the UI thread step by step ([HeldUiThread]), and a step may read the
    // window (the display under it): the app is made once the window exists, never while it opens. Closed meanwhile:
    // the process is ending.
    if (!window.awaitReady()) return
    val app = DesktopApp(cli, test, boot, network, startup, instance, window)
    uiThread.execute {
        if (window.closing) return@execute
        app.show()
    }
}

/**
 * On Linux, the signals that ask the process to end (SIGTERM: a session's logout, `kill`; SIGINT: Ctrl+C in a terminal;
 * SIGHUP: the terminal gone) close [window] as its close button does, so the exit is the app's own ([DesktopApp.close]):
 * the playback's last reports go out and the window goes once the video has let go of it. A signal the process was
 * started ignoring (`nohup`) stays ignored.
 */
private fun closeOnSignals(window: AppWindow) {
    for (name in listOf("TERM", "INT", "HUP")) {
        Signal.handle(Signal(name)) { uiThread.execute { window.onClose(DirectCompositionCloseReason.User) } }
    }
}

/**
 * Where the product's root prepares the app ([RootSession]'s preparation): on the background threads, so it goes on
 * while the UI thread draws the splash, each step holding the UI thread's later work until it ends. What the app
 * starts on the UI thread as it's built (the main dispatcher's tasks) so runs once it's whole, as when the UI thread
 * builds it. A step must never wait for the UI thread.
 */
private object HeldUiThread : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        Dispatchers.Default.dispatch(context) {
            val done = CountDownLatch(1)
            uiThread.execute { done.await() }
            try {
                block.run()
            } finally {
                done.countDown()
            }
        }
    }
}

/**
 * The window and everything in it. Fullscreen is borderless on Windows, the compositor's under Wayland ([AppWindow]).
 * On Windows the playbacks show in the System Media Transport Controls ([WindowsMediaControls]) and switch the
 * display's mode and HDR state ([WindowsDisplayMatching]); on Linux they show through MPRIS ([LinuxMediaControls]). On
 * both the Passthrough setting reaches each playback's mpv ([WindowsDisplayMatching], [LinuxPlaybackOutput]), and with
 * the Discord setting on, the playbacks show on Discord ([DesktopDiscordPresence]). A playing video keeps the display
 * awake ([WindowsDisplayAwake], [LinuxDisplayAwake]) while the window isn't minimized. The app hands the `plezy://` link
 * it started with and the ones later starts hand it ([SingleInstance]) to the product's root, bringing its window
 * forward. Closing hides the window, releases the playback and puts the display back, closes the window once the video
 * has let go of it, then exits ([close]).
 */
private class DesktopApp(
    private val cli: Cli,
    private val test: TestLaunch?,
    private val boot: AppBootstrap,
    private val network: DesktopNetwork,
    /** The product's start, which its root finishes; null for a test session. */
    private val startup: Startup?,
    private val instance: SingleInstance?,
    private val window: AppWindow,
) {
    private val closing = AtomicBoolean(false)
    /** The engines whose mpv hasn't terminated yet: the playing one, and earlier ones still tearing down. */
    private val engines = CopyOnWriteArrayList<MpvPlayerEngine>()
    /** How many playbacks this run has had, which numbers their mpv logs; written on the main thread. */
    @Volatile private var playbacks = 0
    private var app: AppSession? = null

    private val mediaControls: DesktopMediaControls? = when {
        isWindows -> WindowsMediaControls(artworkLoader(boot.graph.http), { window.hwnd }, uiThread, desktopLog)
        // MPRIS as `org.mpris.MediaPlayer2.com.edde746.plezy`, the desktop entry's id.
        isLinux -> LinuxMediaControls("com.edde746.plezy", "Plezy", artworkLoader(boot.graph.http), raise = window::raise, uiThread, desktopLog)
        else -> null
    }?.let { session ->
        DesktopMediaControls(session, getsMediaKeys = isWindows) { command -> test?.event("mediaCommand", mapOf("command" to command.toString())) }
    }

    /**
     * The game controllers ([DesktopGamepad]): on Windows XInput's, and the others through the SDL in the app's
     * resources; the joystick devices on Linux; a test launch's stand-ins instead where it has them. Read from [show]
     * on, while the window has focus.
     */
    private val gamepad: DesktopGamepad? = test?.gamepadStates?.let { states -> DesktopGamepad(window) { XInputGamepads(it, states) } } ?: when {
        isWindows -> {
            val sdl = System.getProperty("compose.application.resources.dir")?.let { Path.of(it, "sdl", "SDL3.dll") }
            DesktopGamepad(window) { events -> GamepadSources(XInputGamepads(events), SdlGamepads(events) { sdl?.let(SdlLibrary::load) }) }
        }
        isLinux -> DesktopGamepad(window) { LinuxJoysticks(it) }
        else -> null
    }

    /**
     * Discord's Rich Presence as this build's Discord application ([BuildDiscordConfig]), or a dev session's
     * ([TestSession.discordApplicationId]); none without one: Settings offers no Discord switch and nothing connects.
     */
    private val discord = test?.session.let { if (it != null) it.discordApplicationId else BuildDiscordConfig.config.applicationId }
        ?.let(::DesktopDiscordPresence)

    /**
     * What this desktop does: HDR where the display under the window can switch it (Windows) or the compositor can show
     * an HDR video plane (Linux); passthrough on Windows and Linux whatever the output, which says nothing there of the
     * formats it takes undecoded; and the total memory, which a large Buffer Size is warned against. Detected when first
     * read.
     */
    private val deviceFeatures by lazy {
        (
            displayMatching?.features()
                ?: DeviceFeatures(hdr = isLinux && WaylandSession.compositorDescribesHdr, audioPassthrough = isLinux)
            ).copy(memoryBytes = DesktopMemory.totalBytes())
    }

    /**
     * Where mpv keeps the GPU shaders it compiled (`gpu-shader-cache-dir`), in the data directory's cache: a user shader
     * that took seconds to compile (ArtCNN's on Direct3D 11) loads at once from the next playback on. Compiled shaders
     * hold nothing of the user's, so a test session whose database is in memory shares the device's.
     */
    private val shaderCache: Path = (test?.dataDir ?: DatabaseFactory.defaultDirectory()).resolve("cache").resolve("mpv-shaders")

    /**
     * The subtitles' fonts ([DesktopSubtitleFonts]): the imported ones in subtitle_fonts/ beside the database; a test
     * session whose database is in memory imports into a temporary folder.
     */
    private val subtitleFonts by lazy {
        val data = test?.dataDir ?: DatabaseFactory.defaultDirectory().takeUnless { test?.session != null }
            ?: Files.createTempDirectory("plezy-fonts")
        DesktopSubtitleFonts(data.resolve("subtitle_fonts"))
    }

    /** The file dialogs over the window ([FileChoosers]). */
    private val files = FileChoosers(window)

    /**
     * The OS's accessibility settings ([SystemAccessibility]): read as the app starts, and again whenever its window
     * comes to the front, as the user may have changed them meanwhile ([refreshAccessibility]). Compose state.
     */
    private var accessibility by mutableStateOf(readAccessibility())

    private val platform = object : PlezyPlatform {
        override val formFactor = FormFactor.DESKTOP
        override val appleTv = false

        override val device = desktopDeviceIdentity()

        /** The main screen's display mode in pixels, for the artwork budgets ([screenArtworkDevice]). */
        override val artworkDevice: ArtworkDevice
            get() = screenArtworkDevice()

        override val artworkCacheDirectory = desktopArtworkCacheDirectory()

        /** The OS's double-click interval, as the window reads it (Windows `GetDoubleClickTime`, the desktop's on Linux). */
        override val playerConfig by lazy { PlayerConfig.defaults(InputProfile.DESKTOP, window.state.doubleClickTimeoutMillis) }

        /** A game controller's press or stick ([DesktopGamepad.nonPointerInput]). */
        override val nonPointerInput: Flow<Unit> = gamepad?.nonPointerInput ?: emptyFlow()

        /** False while the window is minimized (followed in [show]). */
        override var windowVisible by mutableStateOf(true)

        /** A screen reader runs (Windows): the player keeps its controls up. */
        override val assistiveTechnology: Boolean get() = accessibility.screenReader

        /** The OS's animations are off (Windows's Animation effects, the Linux desktop's reduced motion). */
        override val reducedMotion: Boolean get() = accessibility.reducedMotion

        override fun createPlayback(settings: DeviceSettings): PlatformPlayback {
            engines.removeIf { it.awaitReleased(Duration.ZERO) == ReleaseOutcome.RELEASED }
            playbacks++
            // Every playback gets its own engine; a later one logs next to the first (each starts its log file anew).
            val log = cli.mpvLog?.let { if (playbacks == 1) it else it.resolveSibling("${it.fileName.toString().substringBeforeLast('.')}-$playbacks.log") }
            MpvLibrary.select()
            val fonts = this@DesktopApp.subtitleFonts.mpvDirectory()
            val mpv = MpvPlayerEngine(engineOptions(cli, test?.session, log, shaderCache, settings, fonts, if (isLinux) PipeWirePassthrough::codecs else null))
            mpv.setVolume(MpvStartup.volume(settings))
            // Linux's video plane: who tone-maps HDR shown as HDR (the HDR tone mapping setting).
            if (isLinux) mpv.setHdrToneMapping(settings.hdrToneMapping == HdrToneMapping.PLAYER)
            engines += mpv
            test?.onEngine(mpv, playbacks)
            return object : PlatformPlayback {
                override val engine: PlayerEngine = mpv
                override val hardwareDecoder = mpv.hardwareDecoder
                override val runsAmbientLighting = true
                override val mediaControls: MediaControlsHost? = this@DesktopApp.mediaControls
                override val output: PlaybackOutputHost? = displayMatching?.host(mpv) ?: if (isLinux) LinuxPlaybackOutput(mpv) else null

                override fun keepDisplayAwake(awake: Boolean) {
                    displayAwake?.keepAwake(awake)
                }
            }
        }

        /** The music player; the launch's mpv options (`--mpv-opt`, a test run's `mute=yes`) apply to it too. */
        override fun createMusicAudioPlayer(): AudioPlayer {
            MpvLibrary.select()
            return desktopAudioPlayer(engineOptions(cli, test?.session, null, null, DeviceSettings.DEFAULT))
        }

        @Composable
        override fun VideoSurface(engine: PlayerEngine, modifier: Modifier) = MpvVideoSurface(engine as MpvPlayerEngine, window.scope, modifier)

        override fun deviceFeatures(): DeviceFeatures = this@DesktopApp.deviceFeatures

        override val subtitleFonts: SubtitleFonts get() = this@DesktopApp.subtitleFonts

        override val discordPresence: DiscordPresenceHost? = this@DesktopApp.discord

        /** The music session shows in the same SMTC or MPRIS player as a video: one playback at a time. */
        override val musicControls: MediaControlsHost? = this@DesktopApp.mediaControls

        /** The build's Supporter mode and donation link (Bootstrap.supporter); no store and no app icons here. */
        override val supporter: SupporterPlatform = Bootstrap.supporter

        /** DNS-SD for casting over JmDNS, one responder per network interface. */
        override val castDiscovery = JmdnsCastDiscovery()

        /**
         * External players ([DesktopPlayerApps]): VLC, mpv and this system's other known players, found and started as
         * programs or through their URL handlers. Inside the Flatpak only the system default reaches outside its sandbox.
         */
        override val externalPlayers: ExternalPlayerLauncher = DesktopPlayerApps(DesktopSystem.Real(), observer = test?.externalPlayers)

        override val isFullscreen: Boolean get() = window.isFullscreen

        override fun setFullscreen(fullscreen: Boolean) {
            val before = test?.let { WindowProbe.frameRect(window) }
            val changes = fullscreen != window.isFullscreen
            if (changes) placement?.fullscreenChanging(entering = fullscreen)
            window.setFullscreen(fullscreen)
            test?.event(
                "fullscreen",
                mapOf("fullscreen" to window.isFullscreen, "frameBefore" to before, "frameAfter" to WindowProbe.frameRect(window), "monitor" to WindowProbe.monitorRect(window)),
            )
        }

        /** Windows keeps a window above the others; Wayland leaves that to the compositor. */
        override val keepsOnTop: Boolean = isWindows

        override fun setAlwaysOnTop(onTop: Boolean) {
            window.state.alwaysOnTop = onTop
        }

        /** The system browser ([browse]); false where it doesn't take [url], and the app offers it to a phone instead. */
        override suspend fun openUrl(url: String): Boolean = withContext(Dispatchers.IO) { browse(url) }

        // The window's clipboard has no sensitive flag: a secret is copied as any other text (AppPlatform.setClipboardText).
        // A clipboard the OS refuses (another app holds it) is left as it is, as the earlier releases left it.
        override fun setClipboardText(text: String, sensitive: Boolean) {
            window.scope.setClipboardText(text)
        }

        override val downloads: PlatformDownloads = DesktopPlatformDownloads(files)

        override val hasFileDialogs = true

        /**
         * The bundled shaders in the app's resources folder's shaders/ (`compose.application.resources.dir`), the
         * imported ones in custom_shaders/ beside the database (where the earlier releases kept them), ambient
         * lighting's in the data directory's cache; a test session without a data directory, whose database is in
         * memory, uses a temporary folder. Windows renders through libplacebo (`gpu-next`), Linux through mpv's OpenGL
         * renderer on the video plane's OpenGL ES context (the render API), whose failing compute shaders abort libmpv.
         */
        override val shaderFiles = System.getProperty("compose.application.resources.dir")?.let { resources ->
            val data = test?.dataDir ?: DatabaseFactory.defaultDirectory().takeUnless { test?.session != null }
                ?: Files.createTempDirectory("plezy-shaders")
            val renderer = if (isWindows) ShaderRenderer.LIBPLACEBO else ShaderRenderer.OPENGL_ES
            ShaderDirectories(
                renderer,
                BundledShaders.Directory(Path.of(resources, "shaders").toString()),
                data.resolve("cache").resolve("shaders").toString(),
                data.resolve("custom_shaders").toString(),
            )
        }

        override fun saveFile(fileName: String, text: String, done: (SaveResult) -> Unit) = files.saveTextFile(fileName, text, done)

        override fun openFile(opened: (name: String, text: String) -> Unit, failed: () -> Unit) = files.openTextFile(opened, failed)

        override fun openImage(opened: (name: String, bytes: ByteArray) -> Unit, failed: () -> Unit) = files.openImageFile(opened, failed)

        override fun openFont(opened: (bytes: ByteArray) -> Unit, failed: () -> Unit) = files.openFontFile(opened, failed)

        /**
         * The files under [folder] in the app's resources folder (`compose.application.resources.dir`, which the
         * packaged app, Gradle's run task and the harness launcher's argfile set), at any depth.
         */
        override fun bundledTexts(folder: String): List<BundledText> {
            val root = System.getProperty("compose.application.resources.dir")?.let { Path.of(it, folder) }
            if (root == null || !root.isDirectory()) return emptyList()
            return Files.walk(root).use { paths ->
                paths.filter { it.isRegularFile() }.map { BundledText(root.relativize(it).invariantSeparatorsPathString, it.readText()) }.toList()
            }.sortedBy { it.path }
        }

        override fun exit() = close(0)

        /** The product's updates ([desktopUpdates]); a test launch has none. */
        override val updates = if (test == null) desktopUpdates(boot.graph.http, Bootstrap.build) { close(0) } else null
    }

    private val displayMatching = if (isWindows) WindowsDisplayMatching({ window.hwnd }) { name, detail -> test?.event(name, detail) } else null
    private val displayAwake: DisplayAwake? = when {
        isWindows -> WindowsDisplayAwake(desktopLog)
        isLinux -> LinuxDisplayAwake("Plezy", "Playing a video", window.dialogParent as DialogParent.Wayland, desktopLog)
        else -> null
    }

    /** Windows: a wake from sleep reloads the playing engine's audio output ([MpvPlayerEngine.onSystemResume]). */
    private val powerEvents = if (isWindows) windowsDisplayChanges(onResume = { engines.forEach(MpvPlayerEngine::onSystemResume) }) else null

    /** Windows: the window's place, saved as it changes (a test launch's only when it asks). */
    private val placement = if (isWindows && (test == null || test.windowPlacement)) WindowsWindowPlacement(window) else null

    /** The image caches go before the process's memory grows past 1.5 GiB (1 GiB minimized). */
    private val memoryWatchdog = RssWatchdog(RssPolicy.DESKTOP, ::residentMemoryBytes, ImageMemory::bytes, ImageMemory::evict)

    /**
     * The product's root, whose start prepares the app from here on, while the splash still shows ([HeldUiThread]);
     * null for a test session. Built last: the app it prepares reads the platform's fields off the UI thread from then
     * on (a server's first connect reads the display matching through [deviceFeatures], which reads the window).
     */
    private val root = if (test?.session == null) RootSession(boot.graph, platform, checkNotNull(startup), HeldUiThread) else null

    /** Fills the window with the app. On the UI thread, once the window exists. */
    fun show() {
        test?.mark("appCreated")
        val session = test?.session
        // The appearance the app paints, which the window's own paint and chrome follow.
        val appearance: @Composable () -> Appearance?
        val product: @Composable () -> Unit = if (session != null) {
            // A step of the session's launch that fails ends the launch, as a refused option does (exit 2).
            val started = session.app(boot, platform) { reason ->
                System.err.println("plezy: the development launch failed: $reason")
                close(2)
            }
            val app = started.app
            this.app = app
            // Its screens show once it is ready (a dev session's users signed in), as a product start's show a
            // signed-in user's stored session.
            val ready = mutableStateOf(false)
            boot.graph.scope.launch {
                started.ready()
                ready.value = true
            }
            appearance = { app.appearance.collectAsState().value }
            ({ if (ready.value) PlezyApp(app, platform) })
        } else {
            val root = checkNotNull(this.root)
            appearance = { shownAppearance(root) }
            ({ PlezyRoot(root, platform) })
        }
        val content = test?.content(platform, product) ?: product
        test?.onShow(window, root, app)

        // Closing is the app's from now on, no longer the start's.
        window.onClose = { reason -> close(reason.exitCode) }
        val state = window.state
        boot.graph.scope.launch(Dispatchers.Main) {
            // Minimized, the app is in the background and the player lets the display sleep (PlezyPlatform.windowVisible).
            // What the window went through before: it opened while the core started.
            val minimized = snapshotFlow { state.placementMode == WindowPlacementMode.Minimized }
            platform.windowVisible = state.placementMode != WindowPlacementMode.Minimized
            if (platform.windowVisible) boot.onForeground()
            minimized.drop(1).collect { iconified ->
                platform.windowVisible = !iconified
                if (iconified) {
                    boot.onBackground()
                    memoryWatchdog.onBackground()
                } else {
                    boot.onForeground()
                }
            }
        }
        boot.graph.scope.launch(Dispatchers.Main) {
            // The desktop's foreground: the window came back.
            snapshotFlow { state.isFocused }.drop(1).filter { it }.collect {
                boot.onForeground()
                refreshAccessibility()
            }
        }
        placement?.track(boot.graph.scope)
        boot.graph.scope.launch { memoryWatchdog.run() }
        window.setContent {
            if (test != null) LaunchedEffect(test) { test.watchStartup() }
            val palette = framePalette(appearance(), platform.formFactor, isSystemInDarkTheme())
            // The window's own keys, before anything takes them: a game controller's button Steam Input also typed acts once,
            // and a play/pause press the OS's controls also got acts once.
            val keys = Modifier
                .onPreviewKeyEvent { gamepad?.systemKey(it); mediaControls?.leavesKey(it) == true }
                .onKeyEvent { mediaControls?.unhandled(it); false }
            window.Frame(palette, keys) {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    // The OS's text size over the desktop's.
                    LocalDensity provides Density(base.density, base.fontScale * accessibility.textScale),
                    LocalDesktopClock24 provides accessibility.clock24,
                    LocalLayoutProbe provides test?.layoutProbe,
                    LocalHiddenPointerIcon provides Win32PointerIcons.None,
                ) {
                    content()
                }
            }
        }
        test?.mark("contentSet")
        // Windows ending the session (a sign-out, a shutdown): the window raises TERM and waits for the process to end.
        if (isWindows) Signal.handle(Signal("TERM")) { closeWithSession() }
        gamepad?.start()
        cli.link?.let(::openLink)
        instance?.receiveStarts { start ->
            uiThread.execute {
                window.raise(start.activationToken)
                start.link?.let(::openLink)
            }
        }
    }

    /** Hands a link the OS opened Plezy with ([Cli.link], or a later start's) to the product's root, or a test session's app. */
    private fun openLink(url: String) {
        root?.openUrl(url) ?: app?.links?.open(url)
    }

    /**
     * This OS's accessibility settings ([WindowsAccessibility], [LinuxAccessibility]); none elsewhere. A test launch's
     * report has each read. Off the UI thread.
     */
    private fun readAccessibility(): SystemAccessibility {
        val read = when {
            isWindows -> WindowsAccessibility.read()
            isLinux -> LinuxAccessibility.read()
            else -> SystemAccessibility()
        }
        test?.event("accessibility", mapOf("reducedMotion" to read.reducedMotion, "screenReader" to read.screenReader, "textScale" to read.textScale))
        return read
    }

    /** Reads the OS's accessibility settings again off the UI thread, then applies them on it ([accessibility]). */
    private fun refreshAccessibility() {
        boot.graph.scope.launch(Dispatchers.IO) {
            val read = readAccessibility()
            uiThread.execute { accessibility = read }
        }
    }

    /**
     * Exits with [code] as the earlier releases did, the window gone from the screen first so the exit reads as instant:
     * hidden at once (its place saved before), or under Wayland minimized while an engine isn't RELEASED (hiding unmaps
     * the surface its video may still draw on). Then the playback ends and its last reports go out to the server, and the
     * trackers hear the stop ([RootSession.shutdown], [AppSession.shutdownForExit]); the engine terminates on its own
     * thread (the display restore is queued), mpv and the display are waited for, the file dialogs end, and the window
     * closes once every engine is RELEASED: a pending or abandoned video output (a native call that never returned) may
     * still draw into it, so it stays, hidden, until the exit. However far that gets, the process ends [EXIT_DEADLINE]
     * after the close: a step that hangs (the network, the database) never keeps it alive.
     */
    fun close(code: Int) {
        if (!closing.compareAndSet(false, true)) return
        test?.event("close")
        Thread({
            Thread.sleep(EXIT_DEADLINE.inWholeMilliseconds)
            System.err.println("plezy: the shutdown took longer than $EXIT_DEADLINE; exiting")
            test?.finish("exit-deadline")
            Runtime.getRuntime().halt(code)
        }, "shutdown-deadline").apply { isDaemon = true; start() }
        uiThread.execute {
            placement?.saveOnClose()
            if (isLinux && engines.any { it.awaitReleased(Duration.ZERO) != ReleaseOutcome.RELEASED }) window.minimize() else window.hide()
        }
        // A start from now on waits for this process to end and is the next app.
        instance?.stop()
        gamepad?.close()
        Thread({
            runBlocking {
                withTimeoutOrNull(REPORTS_BUDGET) {
                    root?.shutdown()
                    app?.shutdownForExit()
                }
            }
            app?.close()
            val start = System.nanoTime()
            val outcomes = engines.map { it.awaitReleased(TERMINATE_BUDGET) }
            val released = outcomes.all { it == ReleaseOutcome.RELEASED }
            if (!released) System.err.println("plezy: mpv did not terminate within $TERMINATE_BUDGET (${outcomes.joinToString()}); the window is kept until the exit")
            displayMatching?.close()
            mediaControls?.close()
            discord?.close()
            displayAwake?.close()
            powerEvents?.close()
            // Before the window goes: a dialog still open over it ends.
            files.close()
            test?.event("released", mapOf("terminated" to released, "engines" to playbacks, "ms" to (System.nanoTime() - start) / 1_000_000))
            test?.finish(if (released) "ok" else "terminate-timeout")
            if (released) {
                window.close()
                window.awaitClosed()
            }
            network.close()
            boot.close()
            instance?.close()
            exitProcess(code)
        }, "shutdown").start()
    }

    /**
     * Exits as Windows ends the session, which ends the process about five seconds after it asked: only the playback's
     * last reports and the trackers' stop go out, and the process's shutdown hooks put the display back. The window
     * stays, as the UI thread doesn't return to it from here (it runs its tasks until the process ends). On the
     * signal's thread.
     */
    private fun closeWithSession() {
        if (!closing.compareAndSet(false, true)) return
        test?.event("sessionEnd")
        runBlocking {
            withTimeoutOrNull(SESSION_END_BUDGET) {
                root?.shutdown()
                app?.shutdownForExit()
            }
        }
        test?.finish("ok")
        exitProcess(0)
    }

    companion object {
        /** How long the exit's teardown may take before the process ends regardless ([close]). */
        private val EXIT_DEADLINE = 15.seconds

        /** The exit's share of [EXIT_DEADLINE] for the playback's last reports, then for mpv's termination. */
        private val REPORTS_BUDGET = 6.seconds
        private val TERMINATE_BUDGET = 6.seconds

        /** What the last reports may take of the five seconds Windows gives at the session's end ([closeWithSession]). */
        private val SESSION_END_BUDGET = 3.seconds
    }
}
