package com.edde746.plezy.presentation.navigation

import com.edde746.plezy.servers.childScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/** What decides which destinations show ([NavigationTabs.visible]), as it changes. */
data class ShellAvailability(
    val offline: Boolean,
    /** A connected server has live TV: Live TV shows. */
    val hasLiveTv: Boolean,
    /** A catalog source is connected and the Explore tab is on. */
    val hasExplore: Boolean,
    /**
     * Whether the servers offer Live TV and which catalog sources connect are known for the active profile, from their
     * answers or the last ones kept ([KnownLiveTv]): until then the chrome keeps what it shows, and doesn't show yet.
     */
    val decided: Boolean = true,
)

/** The app's navigation chrome: the destinations it shows and the one selected ([ShellStore]). */
data class ShellUiState(
    /** The bar's, rail's and sidebar's destinations, in order. */
    val destinations: List<TopLevelDestination>,
    val selected: TopLevelDestination,
    val offline: Boolean,
    /** "Press back again to exit" shows: a second back now exits ([ShellStore.back]). */
    val exitPrompt: Boolean,
)

/** What [ShellStore.back] did. */
enum class ShellBack {
    /** Popped the shown destination's stack. */
    POPPED,

    /** Showed the first destination, from another's root. */
    FIRST_DESTINATION,

    /** At the first destination's root: armed the exit; the prompt shows ([ShellUiState.exitPrompt]). */
    EXIT_PROMPT,

    /** A second back while the prompt showed: the app exits. */
    EXIT,

    /** The Apple TV at the first destination's root: the system takes back (to the Apple TV's home), unprompted. */
    SYSTEM,
}

/**
 * The navigation chrome's rules over the [navigator]: which destinations show as servers, catalog sources and the
 * network come and go ([availability]), where the app starts, tab selection and back at a destination's root. Main
 * thread only; [close] when the app goes.
 *
 * - Start: [NavigationTabs.startup] with the [preferred] start (the startup section setting); offline the first
 *   destination that shows (Downloads, where the device keeps them). A preferred Explore or Live TV that doesn't show
 *   yet starts on the first destination and opens once it shows, unless the user picked a destination first.
 * - Going offline remembers the destination shown and, when it no longer shows, switches to the first that shows
 *   (Downloads). Coming back online returns to the remembered one when the switch was automatic; picking a destination
 *   while offline cancels that. A destination that stops showing (Explore gone) gives way to the first; Live TV gone
 *   from every server also forgets its stack ([PlezyNavigator.drop]).
 * - [select] ignores a destination that doesn't show.
 * - An [availability] not [ShellAvailability.decided] yet changes nothing: the chrome waits for it to be.
 * - While the player is open the chrome holds what it shows: an [availability] change, going offline included, applies
 *   once the player closes, so a stream plays on through it (and fails on its own when its server is really gone).
 *   The sign-in and the required profile picker hold it the same way, until the app is entered.
 * - [back]: pops the shown stack; at another destination's root shows the first; at the first's root arms the exit for
 *   3 s, and a second back in that window exits. On the Apple TV the system takes that back instead.
 */
class ShellStore(
    private val navigator: PlezyNavigator,
    private val availability: StateFlow<ShellAvailability>,
    preferred: TopLevelDestination?,
    private val appleTv: Boolean,
    /** The device keeps downloads: Downloads shows ([NavigationTabs.visible]). */
    private val downloads: Boolean,
    parentScope: CoroutineScope,
) {
    private val scope = parentScope.childScope()
    private var visible = visibleFor(availability.value)
    /** The availability [visible] follows. */
    private var applied = availability.value
    private var offline = availability.value.offline
    private var hasLiveTv = availability.value.hasLiveTv

    /** Explore or Live TV, preferred at the start but not shown yet: opened once it shows. */
    private var pending: TopLevelDestination? = null

    /** The destination shown when the app went offline, and whether going offline switched away from it. */
    private var lastOnline: TopLevelDestination? = null
    private var autoSwitched = false

    private var exitWindow: Job? = null

    private val mutableState: MutableStateFlow<ShellUiState>
    val state: StateFlow<ShellUiState>

    init {
        navigator.first = visible.first()
        val start = NavigationTabs.startup(visible, preferred.takeIf { !offline })
        when {
            offline || preferred == null -> show(start)
            preferred !in visible -> {
                pending = preferred
                show(start)
            }
            else -> show(preferred)
        }
        mutableState = MutableStateFlow(build())
        state = mutableState.asStateFlow()
        scope.launch { availability.collect { follow() } }
        scope.launch {
            navigator.stacks.collect {
                follow()
                publish()
            }
        }
    }

    /** The user picked [destination] in the chrome; ignored unless it shows. */
    fun select(destination: TopLevelDestination) {
        if (destination !in visible) return
        picked()
        navigator.pick(destination)
    }

    /**
     * The user picked the library [globalKey] in the chrome (a sidebar's library row, Home's library shortcut), which
     * shows Libraries with it selected; [standsFor] is the library Libraries' stack stands for now
     * ([TopLevelDestination.Companion.highlightedLibrary] over it). Libraries shows its stack as it was left only while
     * that stands for the library picked; else at its root, so a title left open under another library doesn't come back
     * in the picked one's place. Ignored unless Libraries shows.
     */
    fun selectLibrary(globalKey: String, standsFor: String?) {
        val libraries = TopLevelDestination.LIBRARIES
        if (standsFor == globalKey || navigator.stacks.value.shown == libraries) return select(libraries)
        if (libraries !in visible) return
        picked()
        navigator.select(libraries)
    }

    /** A destination picked or opened: the start's pending one, an offline switch's return and the armed exit are dropped. */
    private fun picked() {
        pending = null
        if (offline) autoSwitched = false
        disarmExit()
    }

    /**
     * Whether the first destination's root shows, where [back] arms the exit. A desktop keyboard's Escape (outside TV
     * mode) never does that: there it only takes the window out of fullscreen.
     */
    val atFirstRoot: Boolean
        get() = navigator.backStack.value.size == 1 && navigator.stacks.value.shown == visible.first()

    /** Opens [destination] at its root (a library opened from an item, a link); ignored while it doesn't show. */
    fun openAtRoot(destination: TopLevelDestination) {
        // What a player held until it closed applies first: the link that opens [destination] may just have closed it.
        follow()
        if (destination !in visible) return
        picked()
        navigator.select(destination)
    }

    /**
     * Opens [screen] on the shown destination, where it stays (a link's title): what a player held until it closed
     * applies first, and neither the start's pending destination nor the return from offline shows in its place.
     */
    fun open(screen: Route) {
        follow()
        picked()
        navigator.navigate(screen)
    }

    /** Back, from the chrome's or the system's back ([ShellBack] says what it did). */
    fun back(): ShellBack {
        when {
            navigator.backStack.value.size > 1 -> {
                navigator.back()
                return ShellBack.POPPED
            }
            navigator.stacks.value.shown != visible.first() -> {
                disarmExit()
                navigator.pick(visible.first())
                return ShellBack.FIRST_DESTINATION
            }
            appleTv -> return ShellBack.SYSTEM
            exitWindow?.isActive == true -> {
                disarmExit()
                return ShellBack.EXIT
            }
            else -> {
                exitWindow = scope.launch {
                    delay(EXIT_WINDOW)
                    exitWindow = null
                    publish()
                }
                publish()
                return ShellBack.EXIT_PROMPT
            }
        }
    }

    fun close() {
        scope.cancel()
    }

    /**
     * Applies [availability] once it is decided and differs from what shows, unless the player is open or the sign-in or
     * the required picker holds the shown stack: held until the player closes, or the app is entered. Switching away
     * under a gate would leave it on its stack, out of sight, to show again later.
     */
    private fun follow() {
        val next = availability.value
        if (next.decided && next != applied && !navigator.gated && Route.Player !in navigator.stacks.value) changed(next)
    }

    private fun changed(next: ShellAvailability) {
        applied = next
        val wasOffline = offline
        offline = next.offline
        hasLiveTv = next.hasLiveTv
        visible = visibleFor(next)
        navigator.first = visible.first()
        val shown = navigator.stacks.value.shown
        when {
            offline && !wasOffline -> {
                lastOnline = shown
                if (shown !in visible) {
                    autoSwitched = true
                    show(visible.first())
                }
            }
            !offline && wasOffline && autoSwitched -> {
                autoSwitched = false
                show(lastOnline?.takeIf { it in visible } ?: visible.first())
            }
            shown !in visible -> show(visible.first())
        }
        if (!hasLiveTv) navigator.drop(TopLevelDestination.LIVE_TV)
        pending?.takeIf { !offline && it in visible }?.let {
            pending = null
            show(it)
        }
        publish()
    }

    private fun show(destination: TopLevelDestination) {
        disarmExit()
        if (navigator.stacks.value.shown != destination) navigator.pick(destination)
    }

    private fun disarmExit() {
        val armed = exitWindow ?: return
        armed.cancel()
        exitWindow = null
        publish()
    }

    private fun visibleFor(availability: ShellAvailability) =
        NavigationTabs.visible(availability.offline, availability.hasExplore, availability.hasLiveTv, downloads)

    private fun build() = ShellUiState(
        destinations = visible,
        selected = navigator.stacks.value.shown,
        offline = offline,
        exitPrompt = exitWindow != null,
    )

    private fun publish() {
        mutableState.value = build()
    }

    private companion object {
        val EXIT_WINDOW = 3.seconds
    }
}
