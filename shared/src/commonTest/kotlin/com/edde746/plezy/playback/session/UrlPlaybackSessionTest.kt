package com.edde746.plezy.playback.session

import com.edde746.plezy.playback.PlaybackFailure
import dev.edde746.mpv.engine.EngineErrorKind
import dev.edde746.mpv.engine.PlaybackOptions
import dev.edde746.mpv.engine.SubtitleStyle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UrlPlaybackSessionTest {
    private val options = PlaybackOptions(hwdec = "auto", demuxerMaxBytes = 1, demuxerMaxBackBytes = 1, cacheAutomatic = false)

    private fun TestScope.session(engine: ScriptedEngine, url: String = "https://media.example/films/Big%20Buck%20Bunny.mkv?api_key=s3cr3t") =
        UrlPlaybackSession(engine, url, { options }, flowOf(SubtitleStyle.DEFAULT), backgroundScope).also { runCurrent() }

    @Test
    fun aUrlPlaysFromItsStartTitledByItsFileName() = runTest {
        val engine = ScriptedEngine()
        val session = session(engine)
        assertEquals("Big Buck Bunny.mkv", session.info.value.title)
        val load = engine.loads.single()
        assertEquals(0.0, load.startSeconds)
        assertEquals(options, load.options)
        assertEquals(false, engine.pauses.last())
        assertEquals(listOf(SubtitleStyle.DEFAULT), engine.subtitleStyles)
    }

    /** The file loads once the options are read: a pause asked for before that holds. */
    @Test
    fun aPauseAskedForWhileTheUrlOpensHolds() = runTest {
        val engine = ScriptedEngine()
        val read = CompletableDeferred<PlaybackOptions>()
        val session = UrlPlaybackSession(engine, "https://media.example/a.mkv", read::await, flowOf(SubtitleStyle.DEFAULT), backgroundScope)
        runCurrent()
        session.engine.setPaused(true)
        read.complete(options)
        runCurrent()
        assertEquals(1, engine.loads.size)
        assertEquals(true, engine.pauses.last())
    }

    /** The app may open the player before it is in front: paused then, the video plays once it is. */
    @Test
    fun aUrlSaysItIsAboutToPlayUntilItLoadsOrIsPaused() = runTest {
        val engine = ScriptedEngine()
        val session = session(engine)
        assertTrue(session.opensPlaying(), "opening")
        session.engine.setPaused(true)
        assertFalse(session.opensPlaying(), "paused meanwhile")
        session.engine.setPaused(false)
        assertTrue(session.opensPlaying(), "asked to play again")
        engine.open(600.0)
        engine.play(1.0)
        runCurrent()
        assertFalse(session.opensPlaying(), "it plays")
    }

    @Test
    fun aFailedFileShowsTheEngineErrorAndRetryLoadsItAgainWhereItStopped() = runTest {
        val engine = ScriptedEngine()
        val session = session(engine)
        engine.open(600.0)
        engine.play(42.0)
        runCurrent()
        engine.fail("Failed to open https://media.example/films/a.mkv?api_key=s3cr3t", kind = EngineErrorKind.OPEN)
        runCurrent()
        val failure = assertIs<PlaybackFailure.Engine>(session.info.value.failure)
        assertTrue("s3cr3t" !in failure.error.message, failure.error.message)
        session.retry()
        runCurrent()
        assertNull(session.info.value.failure)
        assertEquals(listOf(0.0, 42.0), engine.loads.map { it.startSeconds })
    }

    @Test
    fun aRetrySaysItIsAboutToPlayBeforeItsFileLoads() = runTest {
        val engine = ScriptedEngine()
        var read = CompletableDeferred(options)
        val session = UrlPlaybackSession(engine, "https://media.example/a.mkv", { read.await() }, flowOf(SubtitleStyle.DEFAULT), backgroundScope)
        runCurrent()
        engine.open(600.0)
        engine.play(42.0)
        runCurrent()
        engine.fail("the connection was lost", kind = EngineErrorKind.OPEN)
        runCurrent()
        assertFalse(session.opensPlaying(), "failed")
        read = CompletableDeferred()
        session.retry()
        runCurrent()
        assertTrue(session.opensPlaying(), "retrying")
        assertEquals(1, engine.loads.size)
    }

    @Test
    fun closingReleasesTheEngine() = runTest {
        val engine = ScriptedEngine()
        session(engine).close()
        assertTrue(engine.released)
    }

    @Test
    fun aUrlWithoutAFileIsTitledByItsHostAndAMalformedEscapeStaysAsItIs() {
        assertEquals("media.example", UrlPlaybackSession.fileName("https://media.example/"))
        assertEquals("100%.mkv", UrlPlaybackSession.fileName("file:///videos/100%.mkv"))
    }
}
