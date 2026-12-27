package com.edde746.plezy.app

import kotlin.test.assertNull
import kotlinx.coroutines.flow.first
import com.edde746.plezy.profiles.computePinHash
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.profiles.LocalProfile
import com.edde746.plezy.profiles.ProfileIdentity
import com.edde746.plezy.settings.AppSettings
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * With "ask for a profile on open", a return to the app shows the picker over an open player, which stays paused until
 * a profile is chosen; a backgrounding spent in picture in picture asks for none.
 */
class AppProfileHoldTest {
    private class App(val session: AppSession, val platform: FakeAppPlatform, val graph: AppGraph) {
        val engine get() = platform.playbacks.last().scripted
        val store get() = assertNotNull(session.player.value).store
        val pickerShown get() = session.navigator.backStack.value.any { it == PICKER }
    }

    private suspend fun TestScope.app(pin: String? = null, otherPin: String? = null): App {
        val data = testData()
        data.profiles.upsert(LocalProfile(id = "a", displayName = "Ann", pinHash = pin?.let(::computePinHash), createdAt = 0))
        data.profiles.upsert(LocalProfile(id = "b", displayName = "Ben", pinHash = otherPin?.let(::computePinHash), createdAt = 0))
        ProfileIdentity(data).setActiveProfileId("a")
        data.deviceSettings.set(AppSettings.requireProfileSelectionOnOpen, true)
        val graph = testGraph(data)
        graph.setForeground(true)
        val platform = FakeAppPlatform(formFactor = FormFactor.HANDHELD)
        val app = App(AppSession(graph, platform), platform, graph)
        app.session.play(VIDEO)
        runCurrent()
        app.engine.open(600.0)
        runCurrent()
        assertEquals(listOf(false), app.engine.pauses, "the video plays")
        return app
    }

    private fun TestScope.away(app: App) {
        app.graph.setForeground(false)
        runCurrent()
        app.graph.setForeground(true)
        runCurrent()
    }

    @Test
    fun `the profile picker over a playing video holds it paused until a profile is chosen`() = runTest {
        val app = app()
        away(app)
        assertTrue(app.pickerShown, "the picker shows over the player")
        assertTrue(app.engine.state.paused, "the return didn't start the video: ${app.engine.pauses}")

        app.store.dispatch(PlayerCommand.Play)
        app.store.dispatch(PlayerCommand.TogglePause)
        app.store.dispatch(PlayerCommand.SystemResume)
        runCurrent()
        assertTrue(app.engine.state.paused, "no press starts it under the picker")

        // Audio focus back: the engine starts by itself.
        app.engine.report { it.copy(paused = false) }
        runCurrent()
        assertTrue(app.engine.state.paused, "a start from outside pauses again")

        app.session.onboarding.profileChosen(PICKER)
        runCurrent()
        assertFalse(app.pickerShown)
        assertTrue(app.engine.state.paused, "the same profile chosen, it stays paused")

        app.store.dispatch(PlayerCommand.Play)
        runCurrent()
        assertEquals(false, app.engine.pauses.last(), "the viewer plays it again")
        app.session.close()
    }

    @Test
    fun `under the profile picker the player takes only a pause and nothing else plays`() = runTest {
        val app = app()
        away(app)
        val restarts = app.engine.state.playbackRestarts
        val speed = app.engine.state.speed
        app.store.dispatch(PlayerCommand.SeekTo(60.0))
        app.store.dispatch(PlayerCommand.SetSpeed(2.0))
        app.session.play(PlayRequest.Url("http://h/other.mkv"))
        runCurrent()
        assertEquals(restarts, app.engine.state.playbackRestarts, "no seek")
        assertEquals(speed, app.engine.state.speed)
        assertEquals(1, app.platform.playbacks.size)
        assertTrue(app.pickerShown)
        app.session.close()
    }

    @Test
    fun `a cast of what the held player has opens a player of its own over the picker`() = runTest {
        val app = app()
        away(app)
        app.session.playbacks.play(VIDEO, bySender = true)
        runCurrent()
        assertEquals(2, app.platform.playbacks.size, "a player of its own")
        assertEquals(listOf(PICKER, Route.Player), app.session.navigator.backStack.value.takeLast(2))
        app.engine.open(600.0)
        runCurrent()
        assertEquals(listOf(false), app.engine.pauses, "the cast plays")
        app.session.close()
    }

    @Test
    fun `the picker stays until the picked profiles screens are there`() = runTest {
        val app = app()
        away(app)
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            app.session.navigator.backStack.collect { stack -> if (PICKER !in stack) seen += app.session.profileSession.value.count > 0 }
        }
        app.session.profiles.switchProfile(app.session.profiles.profiles.value.single { it.id == "b" }, pinPrompt = { _, _ -> null })
        app.session.onboarding.profileChosen(PICKER)
        runCurrent()
        assertEquals(listOf(true), seen.distinct())
        app.session.close()
    }

    @Test
    fun `a link that brings the app back picks its profile in the picker with its PIN`() = runTest {
        val app = app(pin = "1234")
        val pin = app.session.onboarding.pin
        app.graph.setForeground(false)
        runCurrent()
        app.session.links.open("plezy://open?profile=a")
        runCurrent()
        assertNull(pin.request.value, "nothing acts out of sight")
        app.graph.setForeground(true)
        runCurrent()
        assertTrue(app.pickerShown)
        assertNotNull(pin.request.value, "the active profile's PIN too")

        pin.cancel()
        runCurrent()
        assertTrue(app.pickerShown, "backing out leaves the picker")
        assertNotNull(app.session.player.value, "and the video under it")

        app.session.links.open("plezy://open?profile=Ann")
        runCurrent()
        pin.submit("1234")
        app.session.navigator.backStack.first { PICKER !in it }
        app.session.close()
    }

    @Test
    fun `a wrong PIN for a link in the picker drops the link and leaves the picker`() = runTest {
        val app = app(pin = "1234")
        val pin = app.session.onboarding.pin
        away(app)
        app.session.links.open("plezy://open?profile=a")
        runCurrent()
        pin.submit("9999")
        runCurrent()
        assertNull(pin.request.value)
        assertTrue(app.pickerShown)
        app.session.close()
    }

    @Test
    fun `a PIN a link asked before the return closes the picker once typed over it`() = runTest {
        val app = app(otherPin = "1234")
        val pin = app.session.onboarding.pin
        app.session.links.open("plezy://open?profile=b")
        runCurrent()
        assertNotNull(pin.request.value)
        away(app)
        assertTrue(app.pickerShown)
        pin.submit("1234")
        app.session.navigator.backStack.first { PICKER !in it }
        assertEquals("b", app.session.profiles.active.value?.id)
        app.session.close()
    }

    @Test
    fun `a link without a profile waits for the pick of a return`() = runTest {
        val app = app()
        app.graph.setForeground(false)
        runCurrent()
        app.session.links.open("plezy://open?profile=nobody")
        app.graph.setForeground(true)
        runCurrent()
        assertTrue(app.pickerShown)
        assertNull(app.session.links.message.value)

        app.session.onboarding.profileChosen(PICKER)
        runCurrent()
        assertNotNull(app.session.links.message.value)
        app.session.close()
    }

    @Test
    fun `a picker that back leaves is no pick for a return`() = runTest {
        val app = app()
        app.session.navigator.back()
        app.session.navigator.navigate(Route.ProfilePicker(required = false))
        away(app)
        assertTrue(app.pickerShown)
        app.session.close()
    }

    @Test
    fun `neither back nor another destination gets around the profile picker of a return`() = runTest {
        val app = app()
        away(app)
        val session = app.session
        assertNotNull(session.profilePicker(PICKER)).back()
        assertTrue(app.pickerShown)

        session.shell.back()
        session.shell.select(TopLevelDestination.SEARCH)
        runCurrent()

        assertEquals(listOf<Route>(PICKER), session.navigator.layout.cover)
        app.session.close()
    }

    @Test
    fun `a video playing on in picture in picture asks for no profile on return`() = runTest {
        val app = app()
        app.store.onPictureInPictureChanged(true)
        away(app)
        assertFalse(app.pickerShown)
        assertEquals(listOf(false), app.engine.pauses, "it played on")

        app.store.onPictureInPictureChanged(false)
        away(app)
        assertTrue(app.pickerShown, "a backgrounding out of picture in picture asks again")
        app.session.close()
    }

    private companion object {
        val VIDEO = PlayRequest.Url("http://h/video.mkv")
        val PICKER = Route.ProfilePicker(required = true, covers = true)
    }
}
