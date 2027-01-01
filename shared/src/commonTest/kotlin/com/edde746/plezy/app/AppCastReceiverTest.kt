package com.edde746.plezy.app

import com.edde746.plezy.cast.CastCommand
import com.edde746.plezy.cast.CastDiscovery
import com.edde746.plezy.cast.CastFailure
import com.edde746.plezy.cast.CastItem
import com.edde746.plezy.cast.CastLink
import com.edde746.plezy.cast.CastMessage
import com.edde746.plezy.cast.CastPeerInfo
import com.edde746.plezy.cast.CastReceiver
import com.edde746.plezy.cast.CastService
import com.edde746.plezy.cast.CastState
import com.edde746.plezy.cast.ServerAccess
import com.edde746.plezy.cast.memoryConnection
import com.edde746.plezy.cast.senderHandshake
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.jellyfin.FakeResponse
import com.edde746.plezy.jellyfin.JellyfinTestServer
import com.edde746.plezy.jellyfin.RecordedRequest
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.music.MusicPlayContext
import com.edde746.plezy.music.MusicPlayContextKind
import com.edde746.plezy.music.MusicPlaybackStatus
import com.edde746.plezy.net.NetworkState
import com.edde746.plezy.playback.session.PlaybackSession
import com.edde746.plezy.presentation.cast.CastDeviceKind
import com.edde746.plezy.presentation.player.MediaCommand
import com.edde746.plezy.settings.AppSettings
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Casts to this app's receiver from a sender linked in memory, on the Jellyfin servers the senders hand over. */
class AppCastReceiverTest {
    /** Answers held until the test lets them go, by host and path. */
    private val held = HashMap<String, CompletableDeferred<Unit>>()

    private val server = JellyfinTestServer(
        handler = { request ->
            held["${request.url.host}${request.path}"]?.await()
            answer(request)
        },
    )

    private val platform = FakeAppPlatform()

    @Test
    fun `a cast of the second version of a title opens that version`() = runTest {
        val app = AppSession(testGraph(http = server.http), platform)
        val sender = link(app.castReceiver)

        sender.send(CastMessage.Load(access("a"), CastItem.Video("movie-1", mediaIndex = 1, mediaSourceId = "src-2", strict = true)))
        runCurrent()

        val opened = (app.playbacks.active.value?.session as? PlaybackSession)?.opened?.value
        assertEquals(1, opened?.mediaIndex, "$opened")
        assertEquals("src-2", opened?.mediaSourceId)
    }

    @Test
    fun `a cast from a Plex server the sender reaches on the local network opens`() = runTest {
        val app = AppSession(testGraph(http = server.http), platform)
        val sender = link(app.castReceiver)

        sender.send(CastMessage.Load(ServerAccess(BackendKind.PLEX, "machine-plex", "Plex", listOf("http://192.168.1.20:32400"), "token-plex"), CastItem.Video("1")))
        runCurrent()

        val opened = (app.playbacks.active.value?.session as? PlaybackSession)?.opened?.value
        assertEquals("1", opened?.item?.id, "${server.requests.map { it.url }}")
    }

    @Test
    fun `the sender shows the logo of the channel zapped to`() = runTest {
        val app = AppSession(testGraph(http = server.http), platform)
        val sender = link(app.castReceiver)
        val states = mutableListOf<CastState>()
        backgroundScope.launch { sender.incoming.collect { message -> (message as? CastMessage.State)?.state?.let(states::add) } }
        val plex = ServerAccess(BackendKind.PLEX, "machine-plex", "Plex", listOf("http://192.168.1.20:32400"), "token-plex")
        sender.send(CastMessage.Load(plex, CastItem.Live("dvr-1", "ch-1")))
        runCurrent()
        val engine = platform.playbacks.single().scripted
        engine.open(0.0)
        runCurrent()
        assertEquals("One" to "/logo/1", states.last().let { it.title to it.thumb })

        backgroundScope.launch { sender.send(CastMessage.Control(CastCommand.Next)) }
        runCurrent()
        engine.open(0.0)
        runCurrent()
        assertEquals("Two" to "/logo/2", states.last().let { it.title to it.thumb })
        app.close()
    }

    @Test
    fun `a channel cast again while it plays opens anew and stays with its sender`() = runTest {
        val app = AppSession(testGraph(http = server.http), platform)
        val sender = link(app.castReceiver)
        val answers = mutableListOf<CastMessage>()
        backgroundScope.launch { sender.incoming.collect(answers::add) }
        val plex = ServerAccess(BackendKind.PLEX, "machine-plex", "Plex", listOf("http://192.168.1.20:32400"), "token-plex")
        repeat(2) {
            sender.send(CastMessage.Load(plex, CastItem.Live("dvr-1", "ch-1")))
            runCurrent()
            platform.playbacks.last().scripted.open(0.0)
            // Past the receiver's wait for the player.
            advanceTimeBy(20_000)
            runCurrent()
        }

        // With one tuner, the server has none for the next until it let go of the last.
        val tunes = { server.requests.count { it.path.endsWith("/tune") } }
        val stop = CompletableDeferred<Unit>().also { held["192.168.1.20/:/timeline"] = it }
        sender.send(CastMessage.Load(plex, CastItem.Live("dvr-1", "ch-1")))
        runCurrent()
        assertEquals(2, tunes())
        stop.complete(Unit)
        runCurrent()
        assertEquals(3, tunes())
        platform.playbacks.last().scripted.open(0.0)
        advanceTimeBy(20_000)
        runCurrent()

        assertEquals(3, platform.playbacks.size)
        assertTrue(platform.playbacks.first().scripted.released, "the first player ends before the second opens")
        assertEquals(emptyList(), answers.filterIsInstance<CastMessage.Failed>())
        assertEquals("One", answers.filterIsInstance<CastMessage.State>().last().state?.title)
        app.close()
    }

    @Test
    fun `a cast from Jellyfin tells the sender the image path of a video and of a channel`() = runTest {
        val app = AppSession(testGraph(http = server.http), platform)
        val sender = link(app.castReceiver)
        val states = mutableListOf<CastState>()
        backgroundScope.launch { sender.incoming.collect { message -> (message as? CastMessage.State)?.state?.let(states::add) } }
        for ((item, thumb) in listOf(
            CastItem.Video("movie-1") to "/Items/movie-1/Images/Primary?tag=poster",
            CastItem.Live("jellyfin", "ch-1") to "/Items/ch-1/Images/Primary?tag=logo",
        )) {
            sender.send(CastMessage.Load(access("a"), item))
            runCurrent()
            platform.playbacks.last().scripted.open(600.0)
            runCurrent()
            assertEquals("machine-a" to thumb, states.last().let { it.serverId to it.thumb })
            assertEquals(thumb.split('/')[2], states.last().itemId)
        }
        app.close()
    }

    @Test
    fun `a cast whose player opens only after the sender was told it failed opens nothing`() = runTest {
        val graph = testGraph(http = server.http)
        val app = AppSession(graph, platform)
        // The music session's teardown holds the player back, past the receiver's wait for it.
        val teardown = CompletableDeferred<Unit>()
        graph.playbackCoordinator.registerMusicSession { teardown.await() }
        val sender = link(app.castReceiver)

        sender.send(CastMessage.Load(access("a"), CastItem.Video("movie-1")))
        val failed = sender.incoming.first { it is CastMessage.Failed }
        teardown.complete(Unit)
        runCurrent()

        assertEquals(CastMessage.Failed(CastFailure.PLAYBACK_FAILED), failed)
        assertNull(app.playbacks.active.value)
        assertEquals(0, platform.playbacks.size)
    }

    @Test
    fun `a music cast whose track fails to start tells the sender it failed and ends the session`() = runTest {
        val app = AppSession(testGraph(http = server.http), platform)
        val sender = link(app.castReceiver)

        sender.send(CastMessage.Load(access("a"), CastItem.Music(listOf("track-1"), 0, "Mix", MusicPlayContextKind.TRACKS)))
        val answer = sender.incoming.first { it is CastMessage.Failed || (it as? CastMessage.State)?.state != null }
        runCurrent()

        assertEquals(CastMessage.Failed(CastFailure.PLAYBACK_FAILED), answer)
        assertEquals(MusicPlaybackStatus.IDLE, app.music.state.value.status)
    }

    @Test
    fun `a cast that can not start leaves the one before playing and under control`() = runTest {
        val casting = casting("movie-1")
        val messages = mutableListOf<CastMessage>()
        backgroundScope.launch { casting.sender.incoming.collect(messages::add) }
        for (item in listOf(CastItem.Live("jellyfin", "gone"), CastItem.Music(listOf("gone"), 0, "Mix", MusicPlayContextKind.TRACKS))) {
            messages.clear()
            casting.sender.send(CastMessage.Load(access("a"), item))
            runCurrent()
            assertEquals(CastMessage.Failed(CastFailure.PLAYBACK_FAILED), messages.single { it is CastMessage.Failed }, "$item")
            advanceTimeBy(1_001)
            assertEquals("movie-1", (messages.last() as? CastMessage.State)?.state?.itemId, "$item")
        }
        assertNotNull(casting.app.castReceiver.handedOver)

        control(casting, CastCommand.Stop)
        assertNull(casting.app.playbacks.active.value)
        assertEquals(1, messages.count { it == CastMessage.Ended })
        casting.app.close()
    }

    @Test
    fun `a player still starting goes when the cast after it can not start`() = runTest {
        val app = AppSession(testGraph(http = server.http), platform)
        val sender = link(app.castReceiver)
        sender.send(CastMessage.Load(access("a"), CastItem.Video("movie-1")))
        runCurrent()
        assertNotNull(app.playbacks.active.value, "its player is up and still loads")

        sender.send(CastMessage.Load(access("a"), CastItem.Live("jellyfin", "gone")))
        sender.incoming.first { it is CastMessage.Failed }
        runCurrent()
        assertNull(app.playbacks.active.value)
        app.close()
    }

    @Test
    fun `music started here while a cast track still loads plays on when the next cast fails`() = runTest {
        val app = AppSession(testGraph(http = server.http), platform)
        val sender = link(app.castReceiver)
        val answer = CompletableDeferred<Unit>().also { held["a.test/Items/track-2/PlaybackInfo"] = it }
        sender.send(CastMessage.Load(access("a"), CastItem.Music(listOf("track-2"), 0, "Mix", MusicPlayContextKind.TRACKS)))
        runCurrent()
        assertEquals("track-2", app.music.state.value.currentTrack?.id)

        val here = MediaItem("here", BackendKind.JELLYFIN, MediaKind.TRACK, title = "Here", serverId = "machine-here")
        backgroundScope.launch { app.music.playFromList(listOf(here), null, MusicPlayContext("Here", MusicPlayContextKind.TRACKS)) }
        runCurrent()
        sender.send(CastMessage.Load(access("a"), CastItem.Live("jellyfin", "gone")))
        sender.incoming.first { it is CastMessage.Failed }
        answer.complete(Unit)
        runCurrent()
        assertEquals("here", app.music.state.value.currentTrack?.id)
        app.close()
    }

    @Test
    fun `a late answer to a cast another cast took over is never stored`() = runTest {
        val graph = testGraph(http = server.http)
        val app = AppSession(graph, platform)
        val sender = link(app.castReceiver)
        val itemA = CompletableDeferred<Unit>().also { held["a.test/Items/movie-1"] = it }
        val healthB = CompletableDeferred<Unit>().also { held["b.test/Users/Me"] = it }

        sender.send(CastMessage.Load(access("a"), CastItem.Video("movie-1")))
        runCurrent()
        assertTrue(server.requests.any { it.url.host == "a.test" && it.path == "/Items/movie-1" }, "A's play asks for its item")
        // B takes over while its server still answers the health check, so A's play still opens meanwhile.
        sender.send(CastMessage.Load(access("b"), CastItem.Video("movie-1")))
        runCurrent()
        itemA.complete(Unit)
        runCurrent()

        assertEquals(emptyList(), graph.data.apiCache.rowsMatching("machine-a", "").map { it.key })
        healthB.complete(Unit)
    }

    @Test
    fun `a receiver whose sockets the system takes back announces itself only in the foreground`() = runTest {
        val announced = Announcements()
        val graph = testGraph(http = server.http)
        AppSession(graph, FakeAppPlatform(castDiscovery = announced, reclaimsSocketsInBackground = true))
        runCurrent()
        assertEquals(emptyList(), announced.live.value, "not before the app comes to the foreground")

        graph.setForeground(true)
        val first = announced.live.first { it.size == 1 }.single()
        graph.setForeground(false)
        runCurrent()
        assertEquals(emptyList(), announced.live.value, "the app left the foreground")
        graph.setForeground(true)
        announced.live.first { it.size == 1 && it.single() !== first }
    }

    @Test
    fun `a return to the foreground listens anew even when the receiver never saw the app leave`() = runTest {
        val announced = Announcements()
        val graph = testGraph(http = server.http)
        AppSession(graph, FakeAppPlatform(castDiscovery = announced, reclaimsSocketsInBackground = true))
        graph.setForeground(true)
        val first = announced.live.first { it.size == 1 }.single()

        graph.setForeground(false)
        graph.setForeground(true)
        announced.live.first { it.size == 1 && it.single() !== first }
        runCurrent()

        assertEquals(2, announced.made, "one new announcement, the old one closed")
    }

    @Test
    fun `elsewhere the receiver announces itself anew once the network is back`() = runTest {
        val announced = Announcements()
        val graph = testGraph(http = server.http)
        AppSession(graph, FakeAppPlatform(castDiscovery = announced))
        val first = announced.live.first { it.size == 1 }.single()

        graph.setNetwork(NetworkState.OFFLINE)
        val offline = announced.live.first { it.size == 1 && it.single() !== first }.single()
        graph.setNetwork(NetworkState.ONLINE)
        announced.live.first { it.size == 1 && it.single() !== offline }
    }

    @Test
    fun `elsewhere the receiver keeps its socket and announcement while the app is in the background`() = runTest {
        val announced = Announcements()
        val graph = testGraph(http = server.http)
        AppSession(graph, FakeAppPlatform(castDiscovery = announced))
        graph.setForeground(true)
        val first = announced.live.first { it.size == 1 }.single()

        graph.setForeground(false)
        runCurrent()
        graph.setForeground(true)
        runCurrent()

        assertSame(first, announced.live.value.single())
        assertEquals(1, announced.made)
    }

    @Test
    fun `an Android TV offers itself only while Plezy shows or plays music`() = runTest {
        val announced = Announcements()
        val graph = testGraph(http = server.http)
        val platform = FakeAppPlatform(castDiscovery = announced, formFactor = FormFactor.TV)
        val app = AppSession(graph, platform)
        runCurrent()
        assertEquals(emptyList(), announced.live.value, "not before it shows")
        graph.setForeground(true)
        announced.live.first { it.size == 1 }
        graph.setForeground(false)
        runCurrent()
        assertEquals(emptyList(), announced.live.value, "a hidden app can't show a video")

        graph.setForeground(true)
        val shown = announced.live.first { it.size == 1 }
        val sender = link(app.castReceiver)
        sender.send(CastMessage.Load(access("a"), CastItem.Music(listOf("track-1", "track-2", "track-3"), 1, "Mix", MusicPlayContextKind.TRACKS)))
        assertEquals("track-2", app.music.state.first { it.currentTrack != null }.currentTrack?.id)
        assertEquals(1, server.requests.count { it.path == "/Items" }, "the tracks come in one request")
        graph.setForeground(false)
        runCurrent()
        assertEquals(shown, announced.live.value, "music plays on there")
        app.close()
    }

    @Test
    fun `a linked sender keeps control of the cast while the app is in the background until casting is turned off`() = runTest {
        val announced = Announcements()
        val graph = testGraph(http = server.http)
        val platform = FakeAppPlatform(castDiscovery = announced, reclaimsSocketsInBackground = true)
        val app = AppSession(graph, platform)
        graph.setForeground(true)
        announced.live.first { it.size == 1 }
        val sender = link(app.castReceiver)
        sender.send(CastMessage.Load(access("a"), CastItem.Video("movie-1")))
        runCurrent()
        platform.playbacks.single().scripted.run {
            open(600.0)
            play(1.0)
        }
        sender.incoming.first { (it as? CastMessage.State)?.state != null }

        graph.setForeground(false)
        runCurrent()
        assertEquals(emptyList(), announced.live.value, "no longer announced")
        sender.send(CastMessage.Control(CastCommand.Stop))

        assertEquals(CastMessage.Ended, sender.incoming.first { it == CastMessage.Ended }, "the sender's Stop ended the cast")
        assertNull(app.playbacks.active.value)
        assertEquals(1, platform.playbacks.size, "the cast never reloaded")
        graph.data.deviceSettings.set(AppSettings.allowCasting, false)
        sender.incoming.collect {}
    }

    /** A handheld receiver whose linked sender cast [item]; the video plays. */
    private class Casting(val graph: AppGraph, val app: AppSession, val sender: CastLink, val platform: FakeAppPlatform) {
        val engine get() = platform.playbacks.last().scripted
    }

    private suspend fun TestScope.casting(item: String, away: Boolean = false, formFactor: FormFactor = FormFactor.HANDHELD): Casting {
        val graph = testGraph(http = server.http)
        graph.setForeground(true)
        val platform = FakeAppPlatform(formFactor = formFactor)
        val app = AppSession(graph, platform)
        val sender = link(app.castReceiver)
        if (away) graph.setForeground(false)
        sender.send(CastMessage.Load(access("a"), CastItem.Video(item)))
        runCurrent()
        platform.playbacks.single().scripted.open(600.0)
        runCurrent()
        return Casting(graph, app, sender, platform)
    }

    private fun TestScope.control(casting: Casting, command: CastCommand) {
        backgroundScope.launch { casting.sender.send(CastMessage.Control(command)) }
        runCurrent()
    }

    /** Something but a person starts the video (audio focus back). */
    private fun TestScope.startsByItself(casting: Casting) {
        casting.engine.report { it.copy(paused = false) }
        runCurrent()
    }

    @Test
    fun `a linked senders Play plays on a phone in the background and what starts by itself doesnt`() = runTest {
        with(casting("movie-1")) {
            graph.setForeground(false)
            runCurrent()
            assertTrue(engine.state.paused, "leaving pauses it")
            startsByItself(this)
            assertTrue(engine.state.paused)

            control(this, CastCommand.TogglePause)
            assertFalse(engine.state.paused, "the sender's Play")
            control(this, CastCommand.TogglePause)
            assertTrue(engine.state.paused, "the sender's Pause")
            startsByItself(this)
            assertTrue(engine.state.paused, "held again")

            graph.setForeground(true)
            runCurrent()
            assertTrue(engine.state.paused, "the sender paused it last")
            app.close()
        }
    }

    @Test
    fun `a linked senders Pause shows the hidden controls and its Play leaves them to hide`() = runTest {
        with(casting("movie-1")) {
            val store = assertNotNull(app.player.value).store
            engine.play(100.0)
            store.dispatch(PlayerCommand.HideControls)
            runCurrent()
            assertFalse(store.state.value.controlsVisible)

            control(this, CastCommand.TogglePause)
            assertTrue(engine.state.paused)
            assertTrue(store.state.value.controlsVisible, "whoever watches sees that it is paused")

            store.dispatch(PlayerCommand.HideControls)
            control(this, CastCommand.TogglePause)
            assertFalse(engine.state.paused)
            assertFalse(store.state.value.controlsVisible)
            app.close()
        }
    }

    @Test
    fun `a linked senders Next plays the next episode on a phone in the background`() = runTest {
        with(casting("episode-1")) {
            graph.setForeground(false)
            runCurrent()
            control(this, CastCommand.Next)
            engine.open(600.0)
            runCurrent()
            assertEquals("episode-2", (app.playbacks.active.value?.session as? PlaybackSession)?.opened?.value?.item?.id)
            assertFalse(engine.state.paused)
            app.close()
        }
    }

    @Test
    fun `a video cast to a phone in the background plays`() = runTest {
        with(casting("movie-1", away = true)) {
            assertFalse(engine.state.paused)
            graph.setForeground(true)
            runCurrent()
            assertFalse(engine.state.paused)
            graph.setForeground(false)
            runCurrent()
            assertTrue(engine.state.paused, "the next leaving pauses it")
            app.close()
        }
    }

    @Test
    fun `a video cast to a phone in the background plays from its own media controls too`() = runTest {
        with(casting("movie-1", away = true)) {
            control(this, CastCommand.TogglePause)
            assertTrue(engine.state.paused)
            val controls = assertNotNull(platform.playbacks.single().systemControls)
            controls.perform(MediaCommand.SystemResume)
            runCurrent()
            assertTrue(engine.state.paused, "nobody asked for that one")
            controls.perform(MediaCommand.Play)
            runCurrent()
            assertFalse(engine.state.paused)
            controls.perform(MediaCommand.TogglePause)
            runCurrent()
            assertTrue(engine.state.paused)
            controls.perform(MediaCommand.TogglePause)
            runCurrent()
            assertFalse(engine.state.paused)
            app.close()
        }
    }

    @Test
    fun `a linked senders Previous that only goes back to the start leaves the video paused in the background`() = runTest {
        with(casting("episode-2")) {
            engine.play(100.0)
            graph.setForeground(false)
            runCurrent()
            control(this, CastCommand.Previous)
            assertEquals(0.0, engine.state.positionSeconds)
            startsByItself(this)
            assertTrue(engine.state.paused)
            app.close()
        }
    }

    @Test
    fun `a linked senders Previous opens the episode before one opened directly held on a phone in the background`() = runTest {
        with(casting("episode-2")) {
            engine.play(2.0)
            graph.setForeground(false)
            runCurrent()
            control(this, CastCommand.Previous)
            engine.open(600.0)
            runCurrent()
            assertEquals("episode-1", (app.playbacks.active.value?.session as? PlaybackSession)?.opened?.value?.item?.id)
            assertTrue(engine.state.paused, "it might have been a restart")
            control(this, CastCommand.TogglePause)
            assertFalse(engine.state.paused, "the sender's Play")
            app.close()
        }
    }

    @Test
    fun `a TV in the background holds a linked senders Play`() = runTest {
        with(casting("movie-1", formFactor = FormFactor.TV)) {
            graph.setForeground(false)
            runCurrent()
            control(this, CastCommand.TogglePause)
            assertTrue(engine.state.paused)
            app.close()
        }
    }

    @Test
    fun `a pairing still asked when the app leaves the foreground is withdrawn`() = runTest {
        val announced = Announcements()
        val graph = testGraph(http = server.http)
        val app = AppSession(graph, FakeAppPlatform(castDiscovery = announced, reclaimsSocketsInBackground = true))
        graph.setForeground(true)
        announced.live.first { it.size == 1 }
        val (receiverEnd, senderEnd) = memoryConnection("10.0.0.2", "10.0.0.1")
        app.castReceiver.accept(receiverEnd)
        val pairing = backgroundScope.async {
            runCatching {
                senderHandshake(senderEnd, PHONE, null, { null }, pair = true, confirm = { _, _ -> }, remember = {}, scope = backgroundScope)
            }
        }
        app.castReceiver.state.first { it.prompt != null }

        graph.setForeground(false)
        runCurrent()

        assertNull(app.castReceiver.state.value.prompt)
        assertTrue(pairing.await().isFailure, "the sender isn't linked")
    }

    /** Links a sender to [receiver] in memory, the receiver's user allowing the pairing; the sender's end of the link. */
    private suspend fun TestScope.link(receiver: CastReceiver): CastLink {
        val (receiverEnd, senderEnd) = memoryConnection("10.0.0.2", "10.0.0.1")
        receiver.accept(receiverEnd)
        backgroundScope.launch {
            receiver.state.first { it.prompt != null }
            delay(1.seconds)
            receiver.approve()
        }
        return senderHandshake(senderEnd, PHONE, null, { null }, pair = true, confirm = { _, _ -> }, remember = {}, scope = backgroundScope)
    }

    /** This device's announcements of its receiver, as the network's senders find them: [live] now, [made] in all. */
    private class Announcements : CastDiscovery {
        val live = MutableStateFlow<List<AutoCloseable>>(emptyList())
        var made = 0

        override fun advertise(instance: String, port: Int, txt: Map<String, String>): AutoCloseable {
            made++
            lateinit var handle: AutoCloseable
            handle = AutoCloseable { live.update { it - handle } }
            live.update { it + handle }
            return handle
        }

        override fun browse(): Flow<List<CastService>> = emptyFlow()

        override fun localAddresses(): Set<String> = emptySet()
    }

    /** Jellyfin server [name] at `http://[name].test`, its machine `machine-[name]`, as its user `user-[name]`. */
    private fun access(name: String) = ServerAccess(
        BackendKind.JELLYFIN, "machine-$name", "Server $name", listOf("http://$name.test"), "token-$name", "user-$name", name, "device-$name",
    )

    private fun answer(request: RecordedRequest): FakeResponse {
        val name = request.url.host.removeSuffix(".test")
        return when (request.path) {
            "/Users/Me", "/Users/user-$name" -> FakeResponse(200, """{"Id":"user-$name","Name":"$name","Policy":{"IsAdministrator":false}}""")
            "/Items/movie-1" -> FakeResponse(200, MOVIE)
            "/LiveTv/Channels" -> FakeResponse(200, """{"Items":[{"Id":"ch-1","Name":"One","ImageTags":{"Primary":"logo"}}],"TotalRecordCount":1}""")
            "/Items/episode-1" -> FakeResponse(200, episode(1))
            "/Items/episode-2" -> FakeResponse(200, episode(2))
            "/Shows/show-1/Episodes" -> FakeResponse(200, """{"Items":[${episode(1)},${episode(2)}],"TotalRecordCount":2,"StartIndex":0}""")
            "/Items/episode-1/PlaybackInfo", "/Items/episode-2/PlaybackInfo" -> FakeResponse(200, """{"PlaySessionId":"play-1","MediaSources":$SOURCES}""")
            // In an order of its own.
            "/Items" -> FakeResponse(200, """{"Items":[${request.query["Ids"].orEmpty().split(',').filter { "gone" !in it }.reversed().joinToString(",") { TRACK.replace("track-1", it) }}]}""")
            "/Items/track-1" -> FakeResponse(200, TRACK)
            "/Items/track-2" -> FakeResponse(200, PLAYABLE_TRACK)
            "/Items/track-2/PlaybackInfo" -> FakeResponse(200, """{"PlaySessionId":"play-2","MediaSources":[{"Id":"track-2","SupportsDirectPlay":true}]}""")
            "/", "/identity" -> FakeResponse(200, """{"MediaContainer":{"machineIdentifier":"machine-plex"}}""")
            "/media/providers" -> FakeResponse(200, PLEX_GUIDE)
            "/livetv/dvrs" -> FakeResponse(200, """{"MediaContainer":{"Dvr":[{"key":"dvr-1"}]}}""")
            "/tv.plex.providers.epg.xmltv:1/lineups/dvr/channels" -> FakeResponse(200, PLEX_CHANNELS)
            "/livetv/dvrs/dvr-1/channels/ch-1/tune", "/livetv/dvrs/dvr-1/channels/ch-2/tune" ->
                FakeResponse(200, """{"MediaContainer":{"Metadata":[{"ratingKey":"airing","key":"/livetv/sessions/1"}]}}""")
            "/video/:/transcode/universal/decision" -> FakeResponse(200, "ok")
            "/library/metadata/1" -> FakeResponse(200, PLEX_EPISODE)
            "/Items/movie-1/PlaybackInfo", "/Items/ch-1/PlaybackInfo" -> FakeResponse(200, """{"PlaySessionId":"play-1","MediaSources":$SOURCES}""")
            else -> FakeResponse(404)
        }
    }

    private fun episode(index: Int) =
        """{"Id":"episode-$index","Type":"Episode","Name":"Episode $index","SeriesId":"show-1","SeriesName":"Show","SeasonId":"season-1",""" +
            """"ParentIndexNumber":1,"IndexNumber":$index,"RunTimeTicks":6000000000,"MediaSources":$SOURCES}"""

    private companion object {
        val PHONE = CastPeerInfo("phone-1", "Phone", "iOS", CastDeviceKind.HANDHELD)
        const val SOURCES = """[{"Id":"src-1","Name":"720p","Container":"mkv","SupportsDirectPlay":true,"MediaStreams":[{"Index":0,"Type":"Video","Height":720}]},""" +
            """{"Id":"src-2","Name":"360p","Container":"mkv","SupportsDirectPlay":true,"MediaStreams":[{"Index":0,"Type":"Video","Height":360}]}]"""
        const val MOVIE = """{"Id":"movie-1","Type":"Movie","Name":"Two Versions","ImageTags":{"Primary":"poster"},"ProductionYear":2026,"MediaSources":$SOURCES}"""

        const val PLEX_EPISODE = """{"MediaContainer":{"Metadata":[{"ratingKey":"1","type":"episode","title":"Pilot","duration":600000,"Media":[""" +
            """{"id":1,"container":"mkv","videoResolution":"720","Part":[{"id":1,"key":"/library/parts/1/file.mkv","Stream":[{"id":1,"streamType":1}]}]}]}]}}"""

        const val PLEX_GUIDE = """{"MediaContainer":{"MediaProvider":[{"identifier":"tv.plex.providers.epg.xmltv:1","protocols":"livetv",""" +
            """"Feature":[{"type":"grid","key":"/tv.plex.providers.epg.xmltv:1/grid"}]}]}}"""
        const val PLEX_CHANNELS = """{"MediaContainer":{"Channel":[{"key":"ch-1","title":"One","number":"1","thumb":"/logo/1"},""" +
            """{"key":"ch-2","title":"Two","number":"2","thumb":"/logo/2"}]}}"""

        /** A track whose playback info the server refuses (404), so its start fails. */
        const val TRACK = """{"Id":"track-1","Type":"Audio","Name":"Unplayable","IsFolder":false}"""
        const val PLAYABLE_TRACK = """{"Id":"track-2","Type":"Audio","Name":"Two","IsFolder":false,"MediaSources":[{"Id":"track-2","Container":"mp3","MediaStreams":[]}]}"""
    }
}
