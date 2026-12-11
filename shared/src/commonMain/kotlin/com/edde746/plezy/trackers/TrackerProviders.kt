package com.edde746.plezy.trackers

import com.edde746.plezy.log.Log
import dev.edde746.trackers.TrackerApp
import dev.edde746.trackers.TrackerLogger
import dev.edde746.trackers.TrackerProvider
import dev.edde746.trackers.TrackerService
import dev.edde746.trackers.TrackerSetup
import dev.edde746.trackers.anilist.AnilistProvider
import dev.edde746.trackers.mal.MalProvider
import dev.edde746.trackers.mdblist.MdblistProvider
import dev.edde746.trackers.simkl.SimklProvider
import dev.edde746.trackers.trakt.TraktProvider
import io.ktor.client.HttpClient

/**
 * This build's client registrations. A blank value makes the services that need it unavailable, so a
 * build without registrations offers no tracker at all. Client ids (and Trakt's secret, which Trakt's device flow
 * needs) ship in the binary, as for every native client of these services; MyAnimeList's and AniList's secrets stay on
 * the relay.
 *
 * @param simklLegacyClientId the Simkl registration of sessions signed in before AUTH V2, which only work with it.
 * @param relayBaseUrl the OAuth relay's base URL (MyAnimeList, AniList).
 */
data class TrackerConfig(
    val traktClientId: String = "",
    val traktClientSecret: String = "",
    val simklClientId: String = "",
    val simklLegacyClientId: String = "",
    val mdblistClientId: String = "",
    val malClientId: String = "",
    val relayBaseUrl: String = "",
) {
    override fun toString(): String = "TrackerConfig(relayBaseUrl=$relayBaseUrl)"
}

/**
 * The services this build can connect, in [TrackerService] order: each one whose registration [config] carries.
 * Trakt, Simkl and MDBList need their client ids, MyAnimeList its client id (for refreshes) and the relay, AniList the
 * relay. A service left out is reported as unavailable, never half-offered. Every request names the app as
 * `plezy/<appVersion>` (Simkl's identity parameters too), and the providers log into Plezy's log.
 */
fun trackerProviders(http: HttpClient, config: TrackerConfig, appVersion: String): List<TrackerProvider> {
    val setup = trackerSetup(http, appVersion)
    return TrackerService.entries.mapNotNull { service ->
        when (service) {
            TrackerService.TRAKT -> config.traktClientId.takeIf { it.isNotBlank() }?.let { TraktProvider(setup, it, config.traktClientSecret) }
            TrackerService.SIMKL -> config.simklClientId.takeIf { it.isNotBlank() }
                ?.let { SimklProvider(setup, it, config.simklLegacyClientId.takeIf(String::isNotBlank)) }
            TrackerService.MDBLIST -> config.mdblistClientId.takeIf { it.isNotBlank() }?.let { MdblistProvider(setup, it) }
            TrackerService.MYANIMELIST ->
                config.malClientId.takeIf { it.isNotBlank() && config.relayBaseUrl.isNotBlank() }?.let { MalProvider(setup, it) }
            TrackerService.ANILIST -> if (config.relayBaseUrl.isNotBlank()) AnilistProvider(setup) else null
            else -> null
        }
    }
}

/** What every provider shares: [http], Plezy as the app ([APP_NAME]/[appVersion]) and Plezy's log. */
internal fun trackerSetup(http: HttpClient, appVersion: String): TrackerSetup =
    TrackerSetup(http, TrackerApp(APP_NAME, appVersion.ifBlank { UNKNOWN_VERSION }), logger = TrackerLog)

/** The library's log lines, in Plezy's log under the trackers' tag. */
internal object TrackerLog : TrackerLogger {
    override fun log(level: TrackerLogger.Level, message: String) {
        val plezyLevel = when (level) {
            TrackerLogger.Level.DEBUG -> Log.Level.DEBUG
            TrackerLogger.Level.INFO -> Log.Level.INFO
            TrackerLogger.Level.WARN -> Log.Level.WARN
            TrackerLogger.Level.ERROR -> Log.Level.ERROR
        }
        Log.log(plezyLevel, TAG, null) { message }
    }

    private const val TAG = "trackers"
}

/** How Plezy names itself to the services: Simkl's `app-name` and every request's user agent. */
private const val APP_NAME = "plezy"

/** The version named when the build has none. */
private const val UNKNOWN_VERSION = "unknown"
