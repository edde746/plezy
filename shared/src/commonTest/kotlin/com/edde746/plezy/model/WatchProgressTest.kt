package com.edde746.plezy.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchProgressTest {
    private val plex = WatchedRule.Plex(thresholdPercent = 90)
    private val jellyfin = WatchedRule.MediaBrowser.JELLYFIN

    @Test
    fun anUnknownDurationNeverCounts() {
        assertFalse(plex.isWatched(positionMs = 1000, durationMs = 0))
        assertFalse(plex.isWatched(positionMs = 1000, durationMs = -1))
        assertFalse(jellyfin.isWatched(positionMs = 1000, durationMs = 0))
    }

    @Test
    fun plexCountsFromItsThresholdInclusively() {
        assertTrue(plex.isWatched(positionMs = 90, durationMs = 100))
        assertFalse(plex.isWatched(positionMs = 89, durationMs = 100))
        assertTrue(plex.isWatched(positionMs = 110, durationMs = 100))
        assertFalse(plex.isWatched(positionMs = 0, durationMs = 100))
    }

    @Test
    fun plexByDefaultCountsFromTheFirstCreditsWhenTheyComeBeforeTheThreshold() {
        val rule = plex.copy(credits = listOf(CreditsMarker(startMs = 88_000, isFinal = false), CreditsMarker(startMs = 97_000, isFinal = true)))

        assertTrue(rule.isWatched(positionMs = 88_000, durationMs = 100_000))
        assertFalse(rule.isWatched(positionMs = 87_999, durationMs = 100_000))
        // Credits after the threshold change nothing.
        assertTrue(plex.copy(credits = listOf(CreditsMarker(95_000, isFinal = true))).isWatched(90_000, 100_000))
    }

    @Test
    fun plexAtTheFinalCreditsWaitsForTheFinalMarkerPastTheThreshold() {
        val rule = plex.copy(
            playedAt = WatchedRule.Plex.PlayedAt.FINAL_CREDITS,
            credits = listOf(CreditsMarker(startMs = 80_000, isFinal = false), CreditsMarker(startMs = 96_000, isFinal = true)),
        )

        assertFalse(rule.isWatched(positionMs = 92_000, durationMs = 100_000), "the threshold alone no longer counts")
        assertTrue(rule.isWatched(positionMs = 96_000, durationMs = 100_000))
    }

    @Test
    fun plexAtTheFirstCreditsIgnoresTheThreshold() {
        val rule = plex.copy(playedAt = WatchedRule.Plex.PlayedAt.FIRST_CREDITS, credits = listOf(CreditsMarker(startMs = 95_000, isFinal = true)))

        assertFalse(rule.isWatched(positionMs = 94_000, durationMs = 100_000))
        assertTrue(rule.isWatched(positionMs = 95_000, durationMs = 100_000))
    }

    @Test
    fun plexFallsBackToTheThresholdWithoutTheMarkerItsBehaviourNeeds() {
        for (playedAt in WatchedRule.Plex.PlayedAt.entries) {
            val rule = plex.copy(playedAt = playedAt, credits = if (playedAt == WatchedRule.Plex.PlayedAt.FINAL_CREDITS) listOf(CreditsMarker(50_000, isFinal = false)) else emptyList())
            assertTrue(rule.isWatched(positionMs = 90_000, durationMs = 100_000), "$playedAt")
            assertFalse(rule.isWatched(positionMs = 89_000, durationMs = 100_000), "$playedAt")
        }
    }

    @Test
    fun plexThresholdOnlyIgnoresCredits() {
        val rule = plex.copy(playedAt = WatchedRule.Plex.PlayedAt.THRESHOLD, credits = listOf(CreditsMarker(startMs = 80_000, isFinal = true)))

        assertFalse(rule.isWatched(positionMs = 85_000, durationMs = 100_000))
    }

    @Test
    fun plexReadsItsPlayedAtValuesAndDefaultsToTheEarliest() {
        assertEquals(WatchedRule.Plex.PlayedAt.FINAL_CREDITS, WatchedRule.Plex.PlayedAt.of(1))
        assertEquals(WatchedRule.Plex.PlayedAt.EARLIEST, WatchedRule.Plex.PlayedAt.of(null))
        assertEquals(WatchedRule.Plex.PlayedAt.EARLIEST, WatchedRule.Plex.PlayedAt.of(7))
    }

    @Test
    fun mediaBrowserCountsStrictlyPastMaxResumePctOrWithinASecondOfTheEnd() {
        assertFalse(jellyfin.isWatched(positionMs = 900_000, durationMs = 1_000_000))
        assertTrue(jellyfin.isWatched(positionMs = 900_001, durationMs = 1_000_000))
        assertTrue(jellyfin.isWatched(positionMs = 999_000, durationMs = 1_000_000))
        assertTrue(WatchedRule.MediaBrowser(5, maxResumePct = 100, minResumeDurationSeconds = 0).isWatched(999_000, 1_000_000))
    }

    @Test
    fun mediaBrowserCountsAShortItemOncePastMinResumePct() {
        assertTrue(jellyfin.isWatched(positionMs = 5_000, durationMs = 100_000), "under five minutes")
        assertFalse(jellyfin.isWatched(positionMs = 4_999, durationMs = 100_000), "below MinResumePct nothing counts")
        assertFalse(jellyfin.isWatched(positionMs = 15_000, durationMs = 300_000), "five minutes is long enough to resume")
        assertTrue(WatchedRule.MediaBrowser.EMBY.isWatched(positionMs = 3_000, durationMs = 119_000))
        assertFalse(WatchedRule.MediaBrowser.EMBY.isWatched(positionMs = 3_000, durationMs = 120_000))
    }

    @Test
    fun mediaBrowserKeepsAResumePointOnlyBetweenItsBounds() {
        assertEquals(0, jellyfin.resumePositionMs(positionMs = 40_000, durationMs = 1_000_000))
        assertEquals(500_000, jellyfin.resumePositionMs(positionMs = 500_000, durationMs = 1_000_000))
        assertEquals(0, jellyfin.resumePositionMs(positionMs = 950_000, durationMs = 1_000_000))
        assertEquals(0, jellyfin.resumePositionMs(positionMs = 50_000, durationMs = 100_000))
    }
}
