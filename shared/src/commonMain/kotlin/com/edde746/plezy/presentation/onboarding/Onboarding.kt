package com.edde746.plezy.presentation.onboarding

import com.edde746.plezy.app.BrowserMode
import com.edde746.plezy.presentation.navigation.PlezyNavigator
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.cover
import com.edde746.plezy.profiles.BootRoute
import kotlinx.coroutines.CompletableDeferred

/**
 * Where the sign-in, profile and connection screens lead ([AccountsHost]), over the app's [navigator].
 *
 * The sign-in ([Route.SignIn]) and the required profile picker take the shown stack alone, without the chrome, until
 * the app is entered: then, once [awaitEntry] returns (the chrome and the first screen can show whole), the destination
 * the stack belongs to shows at its root. Added from inside the app (Settings, the picker, a profile), a connection's
 * flow closes back to the screen it was opened from.
 *
 * @param openUrlAs opens a web link as a mode asks ([com.edde746.plezy.app.AppPlatform.openUrl]); [closeInAppBrowser]
 *   closes the in-app view it showed ([com.edde746.plezy.app.AppPlatform.closeInAppBrowser]).
 * @param exitApp leaves the app (back on a required picker or the sign-in).
 */
class Onboarding(
    private val navigator: PlezyNavigator,
    private val openUrlAs: suspend (String, BrowserMode) -> Boolean,
    private val closeInAppBrowser: () -> Unit,
    private val exitApp: () -> Unit,
    private val isTv: () -> Boolean,
    private val activeProfileId: () -> String? = { null },
    private val awaitEntry: suspend () -> Unit = {},
    /** Waits until the active profile's screens have taken the last one's place. */
    private val awaitScreens: suspend () -> Unit = {},
) : AccountsHost {
    /** Asks for profile PINs: the picker's, a profile's own and the binder's ([com.edde746.plezy.profiles.ProfileServices.pinPrompt]). */
    val pin = PinPrompter()

    /** The sign-in says the device's accounts were lost (Apple TV purged its data) until an account is added. */
    var recoveryRequired: Boolean = false
        private set

    /**
     * The sign-in's Back to the screen that opened it, until an account is added ([enter]). The app is then entered
     * through the picker, which asks a profile's PIN: the sign-in doesn't stand in for it.
     */
    var leaveSignIn: (() -> Unit)? = null
        private set

    override val signingInAgain: Boolean get() = leaveSignIn != null

    private var pendingPick: CompletableDeferred<Boolean>? = null

    /** The borrow [borrowInto] waits for, and its route: leaving that route without a borrow declines it. */
    private var pendingBorrow: Pair<Route.BorrowConnection, CompletableDeferred<Boolean>>? = null

    init {
        navigator.addRemovalListener { route ->
            // Leaving the picker a pick waits for (its Back) declines the pick.
            if (route is Route.ProfilePicker && route.required) {
                pendingPick?.complete(false)
                pendingPick = null
            }
            val (waiting, result) = pendingBorrow ?: return@addRemovalListener
            if (route != waiting) return@addRemovalListener
            pendingBorrow = null
            result.complete(false)
        }
    }

    override val tv: Boolean get() = isTv()

    /** Shows the sign-in or the required picker for [entry]; [BootRoute.MAIN] leaves the app as it is. */
    fun enter(entry: BootRoute, recoveryRequired: Boolean, leaveSignIn: (() -> Unit)? = null) {
        this.recoveryRequired = recoveryRequired
        this.leaveSignIn = leaveSignIn
        when (entry) {
            BootRoute.SIGN_IN -> navigator.replaceStack(listOf(Route.SignIn))
            BootRoute.PICK_PROFILE -> navigator.replaceStack(listOf(Route.ProfilePicker(required = true)))
            BootRoute.MAIN -> Unit
        }
    }

    override fun open(route: Route) = navigator.navigateOverPicker(route)

    /** Settings' Add connection: for the profile active now, so Borrow is offered and a Plex account attaches to it. */
    fun addConnection() = navigator.navigate(Route.AddConnection(activeProfileId()))

    override fun back() {
        navigator.back()
    }

    override fun replace(from: Route, route: Route) {
        navigator.navigateOverPicker(route)
        navigator.remove(from)
    }

    override fun leave(from: Route) {
        navigator.pop(from)
    }

    override suspend fun connectionAdded(from: Route, pickProfile: Boolean) {
        pendingBorrow?.let { (waiting, result) ->
            if (from != waiting) return@let
            // The flow that waits for this borrow closes itself once it has handled it.
            pendingBorrow = null
            result.complete(true)
            return
        }
        recoveryRequired = false
        val profilesStood = leaveSignIn != null
        leaveSignIn = null
        val stack = navigator.backStack.value
        when {
            stack.first() == Route.SignIn ->
                if (pickProfile || profilesStood) navigator.replaceStack(listOf(Route.ProfilePicker(required = true))) else enterApp(Route.SignIn)
            else -> {
                // The flow closes where it is: over the picker covering the app, or under it.
                val cover = stack.cover
                val flow = if (from in cover) cover else stack.dropLast(cover.size)
                navigator.pop(flow.drop(1).firstOrNull { it.isAddFlow } ?: from)
            }
        }
    }

    override suspend fun profileChosen(from: Route) {
        // The picker covers the last profile's screens until the picked one's are there.
        if (from is Route.ProfilePicker && from.covers) awaitScreens()
        pendingPick?.let {
            pendingPick = null
            it.complete(true)
        }
        // A picker at the root of the stack (the boot's, or one a stack switch left there) has nothing under it to pop to.
        if (navigator.backStack.value.first() == from) enterApp(from) else navigator.pop(from)
    }

    /** A link made its profile active: closes the picker covering the app, as a tap on the profile there does. */
    suspend fun profilePickedByLink() {
        navigator.backStack.value.cover.firstOrNull()?.let { profileChosen(it) }
    }

    override fun leavePicker(from: Route) {
        // A return's pick has no answer but a profile: whoever woke the device may not know the last one's PIN.
        if (from is Route.ProfilePicker && from.covers) return exitApp()
        pendingPick?.let {
            pendingPick = null
            it.complete(false)
            navigator.pop(from)
            return
        }
        if (from == Route.ProfilePicker(required = true) && navigator.backStack.value.first() == from) exitApp() else navigator.pop(from)
    }

    override fun signedOut() {
        navigator.replaceStack(listOf(Route.SignIn))
    }

    override fun pickRequired() {
        navigator.replaceStack(listOf(Route.ProfilePicker(required = true)))
    }

    override suspend fun pickProfile(): Boolean = pick(Route.ProfilePicker(required = true))

    /**
     * Covers the app with the picker, for a return to it that asks for a profile, and waits until one was made active;
     * its Back leaves the app. False once the accounts went, and the picker with them.
     */
    suspend fun pickProfileOnReturn(): Boolean = pick(Route.ProfilePicker(required = true, covers = true))

    private suspend fun pick(picker: Route.ProfilePicker): Boolean {
        pendingPick?.let {
            it.complete(false)
            navigator.pop(Route.ProfilePicker(required = true))
        }
        val pick = CompletableDeferred<Boolean>()
        pendingPick = pick
        if (picker.covers) navigator.navigate(picker) else navigator.navigateOverPicker(picker)
        return pick.await()
    }

    override suspend fun borrowInto(profileId: String): Boolean {
        pendingBorrow?.second?.complete(false)
        val route = Route.BorrowConnection(profileId)
        val result = CompletableDeferred<Boolean>()
        pendingBorrow = route to result
        navigator.navigateOverPicker(route)
        return result.await()
    }

    override suspend fun openUrl(url: String, mode: BrowserMode): Boolean = openUrlAs(url, mode)

    override fun closeBrowser() = closeInAppBrowser()

    override fun exit() = exitApp()

    /** Enters the app from [gate], the sign-in or the required picker at the bottom of the stack, unless it left meanwhile. */
    private suspend fun enterApp(gate: Route) {
        awaitEntry()
        if (navigator.backStack.value.first() == gate) navigator.select(navigator.stacks.value.shown)
    }
}

/** A route of a flow that adds a connection: it closes, with the screens over it, once the connection is added. */
private val Route.isAddFlow: Boolean
    get() = this is Route.AddConnection || this is Route.AddPlexAccount || this is Route.AddMediaBrowser ||
        this is Route.AddProfile || this is Route.BorrowConnection

/** What the account screens' stores ask of the app ([Onboarding] in the product). Main thread only. */
interface AccountsHost {
    /** The TV layout: QR sign-in first, Quick Connect started by itself. */
    val tv: Boolean

    /** The sign-in shows over profiles whose sign-ins couldn't be read: what it adds is put back, never to another. */
    val signingInAgain: Boolean get() = false

    fun open(route: Route)

    fun back()

    /** Opens [route] in [from]'s place: Back from it goes where Back from [from] went. */
    fun replace(from: Route, route: Route)

    /** Closes the screen at [from], with what lies over it, if it still shows: its subject is gone. */
    fun leave(from: Route)

    /**
     * A connection was added from [from]'s flow. On the sign-in the app is entered (the picker first when
     * [pickProfile]), once it can show whole; inside the app the flow closes.
     */
    suspend fun connectionAdded(from: Route, pickProfile: Boolean)

    /** The picker at [from] made a profile active; a required one at the bottom enters the app once it can show whole. */
    suspend fun profileChosen(from: Route)

    /** Back on the picker at [from]: a required one at the bottom, or one covering the app, leaves the app. */
    fun leavePicker(from: Route)

    /** Nothing is left to use: back to the sign-in. */
    fun signedOut()

    /** Profiles are left but none is active: the required picker. */
    fun pickRequired()

    /** Opens the required picker over the current screen and waits: true once a profile was made active. */
    suspend fun pickProfile(): Boolean

    /**
     * Opens the borrow screen for profile [profileId] over the current screen and waits: true once a connection was
     * borrowed (the screen stays until the caller closes its flow), false when the user left it without one.
     */
    suspend fun borrowInto(profileId: String): Boolean

    /**
     * Opens the web [url] as [mode] asks: over the app ([BrowserMode.IN_APP_WEB_VIEW], [BrowserMode.IN_APP_BROWSER])
     * or outside it; false when it didn't open so (the device has no such view, or nothing took the link).
     */
    suspend fun openUrl(url: String, mode: BrowserMode): Boolean

    /** Closes the in-app view [openUrl] showed, if it still shows; nothing otherwise. */
    fun closeBrowser()

    fun exit()
}
