package com.edde746.plezy.plex

import com.edde746.plezy.model.CreditsMarker
import com.edde746.plezy.model.WatchedRule
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The server's played rule as a client reads it: `/:/prefs` and the item's metadata in the shapes the Plex Media
 * Server API documents (the prefs sample's `LibraryVideoPlayedAtBehaviour`, a credits marker with `final`).
 */
class PlexWatchedRuleTest {
    private fun prefs(threshold: String, playedAt: String?) = buildString {
        append("""{"MediaContainer":{"size":3,"Setting":[{"id":"FriendlyName","label":"Friendly name","type":"text","default":"","value":"Box"},""")
        append("""{"id":"LibraryVideoPlayedThreshold","label":"Video played threshold","type":"int","default":"90","value":"$threshold","enumValues":"80:80%|85:85%|90:90%|95:95%|100:100%"}""")
        if (playedAt != null) {
            append(""",{"id":"LibraryVideoPlayedAtBehaviour","label":"Video play completion behaviour","type":"text","default":"3","value":"$playedAt",""")
            append(""""enumValues":"0:at selected threshold percentage|1:at final credits marker position|2:at first credits marker position|3:earliest between threshold percent and first credits marker"}""")
        }
        append("]}}")
    }

    /** A 2 h film: its intro, a credits block at 85 % before a mid-credits scene, the final credits at 95 %. */
    private val metadata = """
        {"MediaContainer":{"size":1,"Metadata":[{"ratingKey":"7","key":"/library/metadata/7","type":"movie","title":"Film","duration":7200000,
        "Marker":[{"id":1023,"type":"intro","startTimeOffset":0,"endTimeOffset":60000},
        {"id":1024,"type":"credits","startTimeOffset":6120000,"endTimeOffset":6600000},
        {"final":true,"id":1025,"type":"credits","startTimeOffset":6840000,"endTimeOffset":7200000}]}]}}
    """.trimIndent()

    private fun client(prefs: () -> Pair<String, Int>) = testPlexClient({ request ->
        when (request.url.encodedPath) {
            "/:/prefs" -> prefs().let { (body, status) -> jsonResponse(body, status) }
            "/library/metadata/7" -> jsonResponse(metadata)
            else -> jsonResponse("{}", 404)
        }
    })

    /** The client as playback leaves it: prefs read at connect, the item's metadata read (and cached) to play it. */
    private suspend fun PlexClient.ruleAfterPlaying(): WatchedRule {
        fetchServerPrefs()
        fetchPlaybackExtras("7", null, null, false, false)
        return watchedRule("7")
    }

    @Test
    fun theDefaultBehaviourCountsFromTheFirstCreditsMarker() = runTest {
        val client = client { prefs("90", "3") to 200 }

        val rule = client.ruleAfterPlaying()

        assertEquals(
            WatchedRule.Plex(90, WatchedRule.Plex.PlayedAt.EARLIEST, listOf(CreditsMarker(6_120_000, isFinal = false), CreditsMarker(6_840_000, isFinal = true))),
            rule,
        )
        assertTrue(rule.isWatched(positionMs = 6_408_000, durationMs = 7_200_000), "89 %, past the first credits")
        assertFalse(rule.isWatched(positionMs = 6_000_000, durationMs = 7_200_000))
        client.close()
    }

    @Test
    fun theFinalCreditsBehaviourKeepsTheResumePointPastTheThreshold() = runTest {
        val client = client { prefs("90", "1") to 200 }

        val rule = client.ruleAfterPlaying()

        assertFalse(rule.isWatched(positionMs = 6_480_000, durationMs = 7_200_000), "90 %, before the final credits")
        assertTrue(rule.isWatched(positionMs = 6_840_000, durationMs = 7_200_000))
        client.close()
    }

    @Test
    fun theThresholdBehaviourIgnoresTheMarkersAndReadsNoMetadata() = runTest {
        val client = client { prefs("95", "0") to 200 }
        client.fetchServerPrefs()

        assertEquals(WatchedRule.Plex(95, WatchedRule.Plex.PlayedAt.THRESHOLD), client.watchedRule("7"))
        client.close()
    }

    @Test
    fun aServerThatKeepsItsPrefsFromThisUserGetsItsDefaultsWithTheItemsCredits() = runTest {
        val client = client { "" to 401 }

        val rule = client.ruleAfterPlaying()

        assertTrue(rule.isWatched(positionMs = 6_120_000, durationMs = 7_200_000), "85 %: the default behaviour reads the first credits")
        client.close()
    }

    @Test
    fun anOlderServerWithoutTheBehaviourSettingUsesTheDefault() = runTest {
        val client = client { prefs("90", null) to 200 }

        assertEquals(WatchedRule.Plex.PlayedAt.EARLIEST, (client.ruleAfterPlaying() as WatchedRule.Plex).playedAt)
        client.close()
    }
}
