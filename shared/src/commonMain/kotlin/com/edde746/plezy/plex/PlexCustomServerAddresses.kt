package com.edde746.plezy.plex

import com.edde746.plezy.backend.net.BaseUrlGuess
import com.edde746.plezy.backend.net.canonicalizeBaseUrl
import com.edde746.plezy.backend.net.expandBaseUrlCandidates
import com.edde746.plezy.backend.net.hasUrlScheme
import com.edde746.plezy.log.LogRedaction
import com.edde746.plezy.settings.PlexCustomAddressMode
import com.edde746.plezy.settings.PlexServerAddressConfig
import io.ktor.http.URLParserException
import io.ktor.http.Url
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** Where a server's effective custom address configuration came from. */
enum class PlexAddressSource { USER, AUTOMATIC }

/** Effective custom address list, priority mode, and origin resolved for a single Plex server. */
data class ResolvedPlexServerAddresses(
    val urls: List<String>,
    val mode: PlexCustomAddressMode,
    val source: PlexAddressSource,
) {
    val activeOverride: PlexServerEndpointOverride?
        get() = if (mode == PlexCustomAddressMode.AUTOMATIC || urls.isEmpty()) {
            null
        } else {
            PlexServerEndpointOverride(
                urls = urls,
                exclusive = mode == PlexCustomAddressMode.CUSTOM_ONLY,
            )
        }

    fun isCustomUrl(url: String?): Boolean =
        url != null && activeOverride?.urls?.any { sameEndpointUrl(it, url) } == true
}

/** Custom direct URLs configured for a Plex server. */
data class PlexServerEndpointOverride(
    val urls: List<String>,
    val exclusive: Boolean = false,
)

/**
 * Canonical key for comparing endpoint URLs consistently: trims whitespace and trailing slashes,
 * lowercases scheme and host (keeping IPv6 brackets), omits redundant default ports (`:80` / `:443`),
 * and preserves path case. Falls back to [canonicalizeBaseUrl] when unparseable.
 */
internal fun canonicalEndpointUrl(url: String): String {
    val trimmed = url.trim().trimEnd('/')
    val uri = SimpleUri.parse(trimmed) ?: return canonicalizeBaseUrl(trimmed)
    val scheme = uri.scheme.lowercase()
    val hostLower = normalizedHost(uri.host)
    if (hostLower.isEmpty()) return canonicalizeBaseUrl(trimmed)
    val hostFormatted = if (':' in hostLower) "[$hostLower]" else hostLower
    val defaultPort = when (scheme) {
        "https" -> 443
        "http" -> 80
        else -> -1
    }
    val portPart = if (uri.port > 0 && uri.port != defaultPort) ":${uri.port}" else ""
    val pathPart = uri.path.trimEnd('/')
    val queryPart = uri.query?.let { "?$it" }.orEmpty()
    val fragmentPart = uri.fragment?.let { "#$it" }.orEmpty()
    return "$scheme://$hostFormatted$portPart$pathPart$queryPart$fragmentPart"
}

/** True when [a] and [b] refer to the same canonical endpoint URL. */
internal fun sameEndpointUrl(a: String?, b: String?): Boolean =
    a != null && b != null && canonicalEndpointUrl(a) == canonicalEndpointUrl(b)

/**
 * Process-wide holder for user-configured custom Plex server addresses.
 * All state lives behind a single immutable [Snapshot] stored in an [AtomicReference] so concurrent
 * readers never observe torn updates and candidate lists are pre-built once per settings change.
 */
@OptIn(ExperimentalAtomicApi::class)
object PlexCustomAddresses {
    private const val DEFAULT_PLEX_PORT = 32400
    private val ENTRY_SPLIT = Regex("""[\n,;]+""")
    private val DNS_LABEL = Regex("""^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$""")
    private val ALL_DIGITS = Regex("""^[0-9]+$""")

    private data class PreparedEntries(
        val urls: List<String>,
        val candidates: List<PlexConnectionCandidate>,
    )

    private data class Snapshot(
        val serverConfigs: Map<String, PreparedEntries> = emptyMap(),
        val globalModeOverride: PlexCustomAddressMode? = null,
    ) {
        val effectiveGlobalMode: PlexCustomAddressMode = effectiveGlobalMode(globalModeOverride)
    }

    private val snapshot = AtomicReference(Snapshot())

    /** True when [a] and [b] refer to the same canonical endpoint URL. */
    fun sameUrl(a: String?, b: String?): Boolean = sameEndpointUrl(a, b)

    /** Resolves a nullable stored mode to its effective global connection mode. */
    fun effectiveGlobalMode(mode: PlexCustomAddressMode?): PlexCustomAddressMode =
        mode ?: PlexCustomAddressMode.PREFER_CUSTOM

    /**
     * Splits [raw] on commas, semicolons, or newlines and expands each entry into canonical URLs,
     * returning `(expandedUrls, invalidTokens)`.
     */
    fun parseAddressEntries(raw: String): Pair<List<String>, List<String>> {
        val tokens = raw.split(ENTRY_SPLIT).map(String::trim).filter(String::isNotEmpty)
        if (tokens.isEmpty()) return emptyList<String>() to emptyList()
        val urls = mutableListOf<String>()
        val seen = HashSet<String>()
        val invalid = mutableListOf<String>()
        for (token in tokens) {
            val expanded = expandAddress(token)
            if (expanded.isEmpty()) {
                invalid += token
            } else {
                for (url in expanded) if (seen.add(canonicalEndpointUrl(url))) urls += url
            }
        }
        return urls.toList() to invalid.toList()
    }

    /** Expands a single user-entered IP, hostname, or full http(s) URL into canonical Plex endpoint URL(s). */
    fun expandAddress(rawAddress: String): List<String> {
        val trimmed = rawAddress.trim()
        if (trimmed.isEmpty() || hasUnsafeChars(trimmed)) return emptyList()

        if (hasUrlScheme(trimmed)) {
            val canonical = normalizeUrl(trimmed) ?: return emptyList()
            return listOf(canonical)
        }

        val hostInput = wrapBareIpv6(trimmed)
        val rawAuthority = hostInput.substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in rawAuthority) return emptyList()
        val parsed = SimpleUri.parse("http://$hostInput") ?: return emptyList()
        if (parsed.host.isEmpty() || parsed.query != null || parsed.fragment != null) return emptyList()
        if (parsed.port !in 1..65535) return emptyList()

        val bareHost = normalizedHost(parsed.host)
        if (rawAuthority.startsWith('[') && parseIpLiteral(bareHost)?.size != 16) return emptyList()
        if (parseIpLiteral(bareHost) != null) {
            val authority = hostInput.substringBefore('/')
            val hasExplicitPort = authority.substringAfterLast(']').contains(':')
            val hostToken = if (parseIpLiteral(bareHost)?.size == 16) "[$bareHost]" else bareHost
            val port = if (hasExplicitPort) parsed.port else DEFAULT_PLEX_PORT
            val path = parsed.path.trimEnd('/')
            val url = "http://$hostToken:$port$path"
            val canonical = normalizeUrl(url) ?: return emptyList()
            return listOf(canonical)
        }

        if (!isValidHostname(bareHost)) return emptyList()

        return expandBaseUrlCandidates(
            hostInput,
            listOf(
                BaseUrlGuess("https", null),
                BaseUrlGuess("http", DEFAULT_PLEX_PORT),
            ),
        ).mapNotNull(::normalizeUrl).distinctBy(::canonicalEndpointUrl)
    }

    /** Pure resolution of effective addresses for a server from explicit [configs] and [globalMode] values. */
    fun resolve(
        configs: Map<String, PlexServerAddressConfig>,
        globalMode: PlexCustomAddressMode?,
        serverName: String,
        serverId: String,
    ): ResolvedPlexServerAddresses {
        val idKey = serverId.trim().lowercase()
        val nameKey = serverName.trim().lowercase()
        val entry = configs.entries.firstOrNull { it.key.trim().lowercase() == idKey }?.value
            ?: configs.entries.firstOrNull { it.key.trim().lowercase() == nameKey }?.value
        val urls = entry?.urls?.flatMap(::expandAddress)?.distinctBy(::canonicalEndpointUrl).orEmpty()
        if (urls.isNotEmpty()) {
            return ResolvedPlexServerAddresses(
                urls = urls,
                mode = effectiveGlobalMode(globalMode),
                source = PlexAddressSource.USER,
            )
        }
        return ResolvedPlexServerAddresses(
            urls = emptyList(),
            mode = PlexCustomAddressMode.AUTOMATIC,
            source = PlexAddressSource.AUTOMATIC,
        )
    }

    /** Atomically updates all user-controlled custom address settings in one snapshot swap. */
    fun applySettings(
        configs: Map<String, PlexServerAddressConfig>,
        globalMode: PlexCustomAddressMode?,
    ) {
        val preparedConfigs = prepareConfigs(configs)
        snapshot.store(
            Snapshot(
                serverConfigs = preparedConfigs,
                globalModeOverride = globalMode,
            ),
        )
    }

    fun setServerConfigs(configs: Map<String, PlexServerAddressConfig>) {
        val preparedConfigs = prepareConfigs(configs)
        update { it.copy(serverConfigs = preparedConfigs) }
    }

    fun setGlobalMode(mode: PlexCustomAddressMode?) {
        update { it.copy(globalModeOverride = mode) }
    }

    /** Effective global connection mode across all servers with custom addresses. */
    fun effectiveGlobalMode(): PlexCustomAddressMode = snapshot.load().effectiveGlobalMode

    fun resolveFor(server: PlexServer): ResolvedPlexServerAddresses =
        resolveFor(server.name, server.clientIdentifier)

    fun resolveFor(serverName: String, serverId: String): ResolvedPlexServerAddresses {
        val snap = snapshot.load()
        val idKey = serverId.trim().lowercase()
        val nameKey = serverName.trim().lowercase()
        val globalMode = snap.effectiveGlobalMode

        val structured = snap.serverConfigs[idKey] ?: snap.serverConfigs[nameKey]
        if (structured != null && structured.urls.isNotEmpty()) {
            return ResolvedPlexServerAddresses(
                urls = structured.urls,
                mode = globalMode,
                source = PlexAddressSource.USER,
            )
        }

        return ResolvedPlexServerAddresses(
            urls = emptyList(),
            mode = PlexCustomAddressMode.AUTOMATIC,
            source = PlexAddressSource.AUTOMATIC,
        )
    }

    fun overrideFor(server: PlexServer): PlexServerEndpointOverride? =
        resolveFor(server).activeOverride

    fun overrideFor(serverName: String, serverId: String): PlexServerEndpointOverride? =
        resolveFor(serverName, serverId).activeOverride

    /** True when [url] matches any active custom direct URL configured for the given server. */
    fun isCustomUrl(serverName: String, serverId: String, url: String): Boolean {
        val override = overrideFor(serverName, serverId) ?: return false
        return override.urls.any { sameEndpointUrl(it, url) }
    }

    fun candidatesFor(server: PlexServer): Pair<List<PlexConnectionCandidate>, Boolean> {
        val snap = snapshot.load()
        val globalMode = snap.effectiveGlobalMode
        if (globalMode == PlexCustomAddressMode.AUTOMATIC) return emptyList<PlexConnectionCandidate>() to false
        val exclusive = globalMode == PlexCustomAddressMode.CUSTOM_ONLY
        val idKey = server.clientIdentifier.trim().lowercase()
        val nameKey = server.name.trim().lowercase()

        val structured = snap.serverConfigs[idKey] ?: snap.serverConfigs[nameKey]
        if (structured != null && structured.candidates.isNotEmpty()) {
            return structured.candidates to exclusive
        }

        return emptyList<PlexConnectionCandidate>() to false
    }

    private inline fun update(change: (Snapshot) -> Snapshot) {
        while (true) {
            val current = snapshot.load()
            if (snapshot.compareAndSet(current, change(current))) return
        }
    }

    private fun prepareConfigs(configs: Map<String, PlexServerAddressConfig>): Map<String, PreparedEntries> =
        configs.entries.associate { (k, v) ->
            val urls = v.urls.flatMap(::expandAddress).distinctBy(::canonicalEndpointUrl)
            urls.forEach(LogRedaction::registerServerUrl)
            k.trim().lowercase() to PreparedEntries(urls, urls.mapNotNull(::toCustomCandidate))
        }

    private fun normalizeUrl(input: String): String? {
        if (hasUnsafeChars(input)) return null
        val canonical = canonicalizeBaseUrl(input)
        if (hasUnsafeChars(canonical)) return null
        val authority = canonical.substringAfter("://", missingDelimiterValue = "")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        if (authority.isEmpty() || '@' in authority) return null
        val uri = SimpleUri.parse(canonical) ?: return null
        if (uri.scheme != "http" && uri.scheme != "https") return null
        if (uri.host.isEmpty() || uri.port !in 1..65535) return null
        if (uri.query != null || uri.fragment != null) return null
        val scheme = uri.scheme.lowercase()
        val hostLower = normalizedHost(uri.host)
        val ipBytes = parseIpLiteral(hostLower)
        if (authority.startsWith('[') && ipBytes?.size != 16) return null
        if (ipBytes == null && !isValidHostname(hostLower)) return null
        val hostFormatted = if (ipBytes?.size == 16) "[$hostLower]" else hostLower
        val defaultPort = if (scheme == "https") 443 else 80
        val hasExplicitPort = authority.substringAfterLast(']').contains(':')
        val portPart = if (hasExplicitPort || uri.port != defaultPort) ":${uri.port}" else ""
        val pathPart = uri.path.trimEnd('/')
        val result = "$scheme://$hostFormatted$portPart$pathPart"
        try {
            Url(result)
        } catch (_: URLParserException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        return result
    }

    private fun hasUnsafeChars(input: String): Boolean = input.any { c ->
        c.isWhitespace() || c == '\\' || c.code <= 0x1F || c.code == 0x7F || c.category == CharCategory.FORMAT
    }

    private fun isValidHostname(host: String): Boolean {
        if (host.isEmpty() || host.length > 253 || host.startsWith('.') || host.endsWith('.')) return false
        val labels = host.split('.')
        if (labels.any { !DNS_LABEL.matches(it) }) return false
        // Reject dotted all-numeric strings (such as malformed IPv4 like 10.0.0.999) and numeric-only TLDs.
        if (ALL_DIGITS.matches(labels.last())) return false
        return true
    }

    private fun wrapBareIpv6(input: String): String {
        if (input.startsWith('[')) return input
        val bytes = parseIpLiteral(input)
        return if (bytes != null && bytes.size == 16) "[$input]" else input
    }

    private fun toCustomCandidate(url: String): PlexConnectionCandidate? {
        val uri = SimpleUri.parse(url) ?: return null
        if (uri.scheme != "http" && uri.scheme != "https") return null
        val host = normalizedHost(uri.host)
        if (host.isEmpty()) return null
        val local = isLocalOrPrivateHost(host)
        val ipv6 = parseIpLiteral(host)?.size == 16
        val conn = PlexConnection(
            protocol = uri.scheme,
            address = uri.host,
            port = uri.port,
            uri = url,
            local = local,
            relay = false,
            ipv6 = ipv6,
        )
        return PlexConnectionCandidate(
            connection = conn,
            url = url,
            isPlexDirectUri = PlexServer.isPlexDirectUri(url),
            isHttps = uri.scheme == "https",
            isCustom = true,
        )
    }
}
