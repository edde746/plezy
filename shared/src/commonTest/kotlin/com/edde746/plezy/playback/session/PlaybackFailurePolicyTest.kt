package com.edde746.plezy.playback.session

import com.edde746.plezy.model.ServerCapabilities
import com.edde746.plezy.playback.session.PlaybackFailureAction.FATAL
import com.edde746.plezy.playback.session.PlaybackFailureAction.MEDIA_UNREADABLE
import com.edde746.plezy.playback.session.PlaybackFailureAction.PLAYBACK_NOT_ALLOWED
import com.edde746.plezy.playback.session.PlaybackFailureAction.SERVER_BUSY
import com.edde746.plezy.playback.session.PlaybackFailureAction.SERVER_LIMIT
import com.edde746.plezy.playback.session.PlaybackFailureAction.UNPLAYABLE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackFailurePolicyTest {
    private fun resolve(cause: FailureCause? = null, statuses: Set<Int> = emptySet()) = resolvePlaybackFailureAction(cause, statuses)

    @Test
    fun http403IsTerminalAndOutranksOtherStatuses() {
        assertEquals(PLAYBACK_NOT_ALLOWED, resolve(statuses = setOf(403)))
        assertEquals(PLAYBACK_NOT_ALLOWED, resolve(statuses = setOf(403, 404)))
        assertEquals(PLAYBACK_NOT_ALLOWED, resolve(statuses = setOf(403, 500)))
        assertEquals(PLAYBACK_NOT_ALLOWED, resolve(FailureCause.SERVER_HTTP_503, setOf(403)))
    }

    @Test
    fun http404IsTerminal() {
        assertEquals(MEDIA_UNREADABLE, resolve(statuses = setOf(404)))
        assertEquals(MEDIA_UNREADABLE, resolve(FailureCause.SERVER_HTTP_404))
    }

    @Test
    fun http500IsTerminalAndOutranks404() {
        assertEquals(SERVER_LIMIT, resolve(statuses = setOf(500)))
        assertEquals(SERVER_LIMIT, resolve(FailureCause.SERVER_HTTP_LIMIT))
        assertEquals(SERVER_LIMIT, resolve(statuses = setOf(404, 500)))
    }

    @Test
    fun http509InsufficientBandwidthIsTheServersLimitAndOutranks404() {
        assertEquals(SERVER_LIMIT, resolve(statuses = setOf(509)))
        assertEquals(SERVER_LIMIT, resolve(statuses = setOf(404, 509)))
        assertEquals(SERVER_LIMIT, resolve(FailureCause.SERVER_HTTP_503, setOf(509)))
        assertTrue(509 in FATAL_PLAYBACK_HTTP_STATUSES)
    }

    @Test
    fun theWatchdogs503IsTerminalAndALatchedStatusOutranksIt() {
        assertEquals(SERVER_BUSY, resolve(FailureCause.SERVER_HTTP_503))
        assertEquals(SERVER_LIMIT, resolve(FailureCause.SERVER_HTTP_503, setOf(500)))
        assertEquals(MEDIA_UNREADABLE, resolve(FailureCause.SERVER_HTTP_503, setOf(404)))
    }

    @Test
    fun anAudioOutputFailureIsTerminalWhateverElseApplies() {
        assertEquals(FATAL, resolve(FailureCause.AUDIO_OUTPUT))
        assertEquals(FATAL, resolve(FailureCause.AUDIO_OUTPUT, setOf(404)))
    }

    @Test
    fun aStreamMpvGaveUpOnIsUnplayable() {
        assertEquals(UNPLAYABLE, resolve(FailureCause.STREAM_INIT))
    }

    @Test
    fun anErrorWithNoServerStatusIsFatal() {
        assertEquals(FATAL, resolve())
        assertEquals(FATAL, resolve(statuses = setOf(503)))
        assertEquals(FATAL, resolve(FailureCause.OPEN_TIMED_OUT))
    }

    private fun offers(
        capabilities: ServerCapabilities? = ServerCapabilities(forcedTranscode = true),
        directPlay: Boolean = true,
        fallbackAlreadyUsed: Boolean = false,
    ) = offersTranscode(capabilities, directPlay, fallbackAlreadyUsed)

    @Test
    fun aDirectPlayOnAServerThatForcesTranscodesOffersATranscode() {
        assertTrue(offers())
    }

    @Test
    fun noServerAndServersThatCantForceATranscodeGetNoOffer() {
        assertFalse(offers(capabilities = null))
        assertFalse(offers(capabilities = ServerCapabilities(forcedTranscode = false)))
        assertFalse(offers(capabilities = ServerCapabilities(forcedTranscode = true, videoTranscoding = false)))
    }

    @Test
    fun anOpenTheServerAlreadyTranscodedGetsNoOffer() {
        assertFalse(offers(directPlay = false))
    }

    @Test
    fun anItemThatAlreadyTriedTheTranscodeGetsNoSecondOffer() {
        assertFalse(offers(fallbackAlreadyUsed = true))
    }
}
