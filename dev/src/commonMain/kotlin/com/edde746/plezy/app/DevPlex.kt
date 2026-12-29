package com.edde746.plezy.app

import com.edde746.plezy.net.PlezyHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import io.ktor.http.takeFrom
import io.ktor.util.AttributeKey
import kotlinx.io.IOException

/**
 * The session's HTTP client: with `--dev-plex fixture`, plex.tv answered from recorded responses (a new PIN that is
 * never claimed, so the sign-in waits on its code; `expired`: one plex.tv no longer knows, so it expires as it is
 * first checked; `no-address`: one claimed at its first check, by an account whose only server is listed without a
 * connection) and every other host refused; with `--dev-plex <server url>`, plex.tv answered by an account that owns
 * the Plex Media Server at that URL (its PIN claimed at its first check) and every other host reached as the product
 * reaches it; otherwise the product's. While the session holds the device offline (`offline=true`, [holdDevOffline])
 * every request fails as it does without a network.
 */
fun DevLaunch.httpClient(appVersion: String): HttpClient {
    val client = when (val plex = plex) {
        null -> PlezyHttpClient.create(appVersion)
        is DevPlex.Owner -> ownerPlexTv(plex, appVersion)
        else -> recordedPlexTv(plex)
    }
    client.plugin(HttpSend).intercept { request ->
        if (client.attributes.getOrNull(HELD_OFFLINE) == true) throw IOException("${request.url.host}: no network (held offline)")
        execute(request)
    }
    return client
}

/** Holds the session's requests offline ([held]) or lets them out again, as [DevLaunch.httpClient] made the client. */
internal fun HttpClient.holdDevOffline(held: Boolean) {
    attributes.put(HELD_OFFLINE, held)
}

private val HELD_OFFLINE = AttributeKey<Boolean>("DevHeldOffline")

/**
 * `--dev-plex <fixture|expired|no-address|[unnamed=]server url>`: where plex.tv's answers come from, whether its PINs
 * expire or its account's server has no address, or the Plex Media Server its account owns ([Owner]: a server that takes
 * requests without a token, as an unclaimed one on the local network does), with `unnamed=` listed with an empty name.
 */
sealed interface DevPlex {
    data object Fixture : DevPlex
    data object Expired : DevPlex
    data object NoAddress : DevPlex
    data class Owner(val serverUrl: String, val named: Boolean = true) : DevPlex

    companion object {
        fun parse(value: String): DevPlex = when {
            value == "fixture" -> Fixture
            value == "expired" -> Expired
            value == "no-address" -> NoAddress
            value.startsWith("http://") || value.startsWith("https://") -> Owner(value.trimEnd('/'))
            value.startsWith("unnamed=http") -> Owner(value.removePrefix("unnamed=").trimEnd('/'), named = false)
            else -> throw IllegalArgumentException("needs fixture, expired, no-address or a server's http(s) URL, got '$value'")
        }
    }
}

private fun recordedPlexTv(plex: DevPlex): HttpClient = HttpClient(MockEngine) {
    engine {
        addHandler { request ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            val path = request.url.encodedPath
            when {
                plex == DevPlex.NoAddress && path == "/api/v2/resources" -> respond(NO_ADDRESS_RESOURCES, HttpStatusCode.OK, json)
                request.url.host != "plex.tv" -> respond("", HttpStatusCode.ServiceUnavailable)
                request.method == HttpMethod.Post && path == "/api/v2/pins" ->
                    respond(if (request.url.parameters["strong"] == "true") PIN_CREATED else SHORT_PIN_CREATED, HttpStatusCode.Created, json)
                plex == DevPlex.Expired -> respond("", HttpStatusCode.NotFound)
                plex == DevPlex.NoAddress && path.startsWith("/api/v2/pins/") ->
                    respond("""{"id":${path.substringAfterLast('/')},"code":"6TWW","authToken":"$OWNER_TOKEN"}""", HttpStatusCode.OK, json)
                request.method == HttpMethod.Get && path == "/api/v2/pins/$PIN_ID" -> respond(PIN_WAITING, HttpStatusCode.OK, json)
                request.method == HttpMethod.Get && path == "/api/v2/pins/$SHORT_PIN_ID" -> respond(SHORT_PIN_CREATED, HttpStatusCode.OK, json)
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
    }
}

/**
 * plex.tv as the account that owns [owner]'s server answers it: a PIN claimed at its first check, the account, its Plex
 * Home of one admin and its one server ("Owned Plex", identified as the server says, at that URL). Other plex.tv
 * hosts (Discover, the watchlist) answer nothing; every other request goes out through the product's client.
 */
private fun ownerPlexTv(owner: DevPlex.Owner, appVersion: String): HttpClient {
    val serverUrl = owner.serverUrl
    val product = PlezyHttpClient.create(appVersion)
    return HttpClient(MockEngine) {
        engine {
            addHandler { request ->
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                val host = request.url.host
                val path = request.url.encodedPath
                when {
                    host != "plex.tv" && host != "clients.plex.tv" && !host.endsWith(".plex.tv") -> {
                        val response = product.request {
                            url.takeFrom(request.url)
                            method = request.method
                            headers.appendAll(request.headers)
                            setBody(request.body)
                        }
                        val kept = Headers.build {
                            appendAll(response.headers)
                            remove(HttpHeaders.ContentEncoding)
                            remove(HttpHeaders.ContentLength)
                            remove(HttpHeaders.TransferEncoding)
                        }
                        respond(response.bodyAsBytes(), response.status, kept)
                    }
                    host != "plex.tv" && host != "clients.plex.tv" -> respond("", HttpStatusCode.NotFound)
                    request.method == HttpMethod.Post && path == "/api/v2/pins" ->
                        respond(if (request.url.parameters["strong"] == "true") PIN_CREATED else SHORT_PIN_CREATED, HttpStatusCode.Created, json)
                    request.method == HttpMethod.Get && path.startsWith("/api/v2/pins/") ->
                        respond("""{"id":${path.substringAfterLast('/')},"code":"OWNER","authToken":"$OWNER_TOKEN"}""", HttpStatusCode.OK, json)
                    request.method == HttpMethod.Get && path == "/api/v2/user" -> respond(OWNER_USER, HttpStatusCode.OK, json)
                    request.method == HttpMethod.Get && path == "/api/v2/home/users" ->
                        respond("""{"id":1,"users":[$OWNER_USER]}""", HttpStatusCode.OK, json)
                    request.method == HttpMethod.Get && path == "/api/v2/user/profile" -> respond("{}", HttpStatusCode.OK, json)
                    request.method == HttpMethod.Post && path.startsWith("/api/v2/home/users/") && path.endsWith("/switch") ->
                        respond(OWNER_USER, HttpStatusCode.OK, json)
                    request.method == HttpMethod.Get && path == "/api/v2/resources" -> {
                        val identity = product.get("$serverUrl/identity") { header(HttpHeaders.Accept, "application/json") }.bodyAsText()
                        val machine = Regex("\"machineIdentifier\"\\s*:\\s*\"([^\"]+)\"").find(identity)?.groupValues?.get(1)
                            ?: error("$serverUrl/identity names no machineIdentifier: $identity")
                        val url = Url(serverUrl)
                        val name = if (owner.named) "Owned Plex" else ""
                        val resource = """{"name":"$name","device":"DESKTOP-PLEX","product":"Plex Media Server","provides":"server","clientIdentifier":"$machine",""" +
                            """"accessToken":"$OWNER_TOKEN","owned":true,"connections":[{"protocol":"${url.protocol.name}","address":"${url.host}",""" +
                            """"port":${url.port},"uri":"$serverUrl","local":true,"relay":false,"IPv6":false}]}"""
                        respond("[$resource]", HttpStatusCode.OK, json)
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
        }
    }
}

private const val OWNER_TOKEN = "dev-plex-owner-token"
private const val OWNER_USER =
    """{"id":1,"uuid":"dev-plex-owner","username":"owner","title":"owner","email":"owner@example.invalid","thumb":"",""" +
        """"authToken":"$OWNER_TOKEN","admin":true,"restricted":false,"protected":false,"hasPassword":false}"""

private const val NO_ADDRESS_RESOURCES =
    """[{"name":"Dev Plex","product":"Plex Media Server","provides":"server","clientIdentifier":"dev-plex",""" +
        """"accessToken":"$OWNER_TOKEN","owned":true,"connections":[]}]"""

private const val PIN_ID = 2_103_465_201
private const val SHORT_PIN_ID = 1_013_914_539

// plex.tv's answers to `POST /api/v2/pins?strong=true` and `GET /api/v2/pins/{id}` before the PIN is claimed, recorded
// with this app's product name and a made-up client identifier.
private const val PIN_CREATED = """{"id":$PIN_ID,"code":"8pm7hgxk4fb2vwbn5bwjrn6k1","product":"Plezy","trusted":false,"qr":"https://plex.tv/api/v2/pins/qr/8pm7hgxk4fb2vwbn5bwjrn6k1","clientIdentifier":"6f1c2b9e-4d3a-4e8f-9b7c-1a2d3e4f5a6b","location":{"code":"SE","european_union_member":true,"continent_code":"EU","country":"Sweden","city":"Stockholm","time_zone":"Europe/Stockholm","postal_code":"111 20","in_privacy_restricted_country":false,"in_privacy_restricted_region":false,"subdivisions":"Stockholm","coordinates":"59.3293, 18.0686"},"expiresIn":1800,"createdAt":"2026-11-06T12:00:00Z","expiresAt":"2026-11-06T12:30:00Z","authToken":null,"newRegistration":null}"""
private const val PIN_WAITING = PIN_CREATED

// plex.tv's answer to `POST /api/v2/pins?strong=false` (the same before the PIN is claimed), recorded likewise.
private const val SHORT_PIN_CREATED = """{"id":$SHORT_PIN_ID,"code":"6TWW","product":"Plezy","trusted":false,"qr":"https://plex.tv/api/v2/pins/qr/6TWW","clientIdentifier":"6f1c2b9e-4d3a-4e8f-9b7c-1a2d3e4f5a6b","location":{"code":"SE","european_union_member":true,"continent_code":"EU","country":"Sweden","city":"Stockholm","time_zone":"Europe/Stockholm","postal_code":"111 20","in_privacy_restricted_country":false,"in_privacy_restricted_region":false,"subdivisions":"Stockholm","coordinates":"59.3293, 18.0686"},"expiresIn":900,"createdAt":"2026-11-14T11:10:01Z","expiresAt":"2026-11-14T11:25:01Z","authToken":null,"newRegistration":null}"""

/** `--dev-entry`: where the session enters ([DevLaunch.entry]). */
enum class DevEntry { MAIN, BOOT }
