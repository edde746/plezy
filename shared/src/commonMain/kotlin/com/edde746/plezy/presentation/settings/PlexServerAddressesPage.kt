package com.edde746.plezy.presentation.settings

import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.log.Log
import com.edde746.plezy.plex.PlexCustomAddresses
import com.edde746.plezy.plex.sameEndpointUrl
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.PlexCustomAddressMode
import com.edde746.plezy.settings.PlexServerAddressConfig
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Severity level for the inline connection-test result banner. */
enum class PlexTestBannerKind { SUCCESS, WARNING, FAILURE }

/** Inline summary banner shown after probing custom Plex server addresses. */
data class PlexTestBanner(
    val kind: PlexTestBannerKind,
    val message: String,
)

/** Full UI state for [SettingsPageId.PLEX_SERVER_ADDRESSES] (either server list + global mode, or single-server editor). */
data class PlexServerAddressesUiState(
    val serverId: String?,
    val loading: Boolean = true,
    val servers: List<ServerEndpointSummary> = emptyList(),
    val globalMode: PlexCustomAddressMode = PlexCustomAddressMode.PREFER_CUSTOM,
    val server: ServerEndpointSummary? = null,
    val urls: List<String> = emptyList(),
    val mode: PlexCustomAddressMode = PlexCustomAddressMode.AUTOMATIC,
    val testing: Boolean = false,
    val reconnecting: Boolean = false,
    val probeResults: Map<String, PlexAddressProbeResult> = emptyMap(),
    val testBanner: PlexTestBanner? = null,
) {
    val canResetToAutomatic: Boolean get() = urls.isNotEmpty()
}

/** Concise human-readable summary of a server's custom address status (for server lists and status banners). */
fun plexServerModeSummary(ep: ServerEndpointSummary): String {
    val count = ep.configuredUrls.size
    return when {
        count == 0 || ep.mode == PlexCustomAddressMode.AUTOMATIC -> T.settings.plexServerSummaryAutomatic
        ep.mode == PlexCustomAddressMode.CUSTOM_ONLY ->
            if (count == 1) T.settings.plexServerSummaryOnlyOne else T.settings.plexServerSummaryOnlyMany(count.toString())
        else ->
            if (count == 1) T.settings.plexServerSummaryPreferOne else T.settings.plexServerSummaryPreferMany(count.toString())
    }
}

/** Concise human-readable active connection line (e.g. `Active (Direct): http://...` or `Offline`). */
fun plexServerActiveLine(ep: ServerEndpointSummary): String = when {
    !ep.online -> ep.networkLabel
    ep.activeUrl != null -> "${T.settings.plexServerAddressActive} (${ep.networkLabel}): ${ep.activeUrl}"
    else -> ep.networkLabel
}

/**
 * Store for [SettingsPageId.PLEX_SERVER_ADDRESSES]:
 * - When [serverId] is null: lists all connected Plex servers with live endpoint summaries, exposes the global
 *   3-way connection mode (`Prefer Custom Addresses` / `Only Use Custom Addresses` / `Automatic (plex.tv)`), and
 *   provides Reconnect Servers.
 * - When [serverId] is non-null: manages that server's ordered list of custom URLs (add, edit, reorder, remove),
 *   live identity/latency probing, reconnect, and reset to automatic.
 */
class PlexServerAddressesPage internal constructor(
    private val settings: DeviceSettingsRepository,
    private val session: SettingsSession,
    val serverId: String?,
    parentScope: CoroutineScope,
) {
    private val scope = parentScope.childScope()
    private val writeLock = Mutex()
    private var testJob: Job? = null

    private val _state = MutableStateFlow(PlexServerAddressesUiState(serverId = serverId))
    val state: StateFlow<PlexServerAddressesUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<SettingsEvent.Message>(extraBufferCapacity = 8)
    val messages: SharedFlow<SettingsEvent.Message> = _messages.asSharedFlow()

    private var latestGlobalMode: PlexCustomAddressMode? = null

    private data class SettingsSnapshot(
        val configs: Map<String, PlexServerAddressConfig>,
        val globalMode: PlexCustomAddressMode?,
    )

    init {
        val keys = listOf(
            AppSettings.plexServerAddressConfigs,
            AppSettings.plexCustomAddressMode,
        )
        @Suppress("UNCHECKED_CAST")
        val settingsFlow = settings.observe(keys).map { values ->
            SettingsSnapshot(
                configs = values[0] as Map<String, PlexServerAddressConfig>,
                globalMode = values[1] as PlexCustomAddressMode?,
            )
        }
        scope.launch {
            combine(session.serverEndpoints, settingsFlow) { endpoints, snap -> endpoints to snap }
                .collect { (endpoints, snap) ->
                    latestGlobalMode = snap.globalMode
                    publish(endpoints, snap)
                }
        }
    }

    private fun publish(endpoints: List<ServerEndpointSummary>, snap: SettingsSnapshot) {
        val current = _state.value
        val effectiveGlobal = PlexCustomAddresses.effectiveGlobalMode(snap.globalMode)
        val updatedServers = endpoints.map { ep ->
            val resolved = PlexCustomAddresses.resolve(snap.configs, snap.globalMode, ep.name, ep.serverId)
            ep.copy(
                isCustom = resolved.isCustomUrl(ep.activeUrl),
                configuredUrls = resolved.urls,
                mode = resolved.mode,
            )
        }
        val target = serverId?.let { id ->
            updatedServers.firstOrNull { it.serverId.equals(id, ignoreCase = true) }
        }
        if (target == null) {
            _state.value = current.copy(
                loading = false,
                servers = updatedServers,
                globalMode = effectiveGlobal,
                server = null,
            )
            return
        }
        val resolved = PlexCustomAddresses.resolve(snap.configs, snap.globalMode, target.name, target.serverId)
        val urlsChanged = current.urls != resolved.urls
        if (urlsChanged) {
            testJob?.cancel()
            testJob = null
        }
        _state.value = current.copy(
            loading = false,
            servers = updatedServers,
            globalMode = effectiveGlobal,
            server = target,
            urls = resolved.urls,
            mode = resolved.mode,
            testing = if (urlsChanged) false else current.testing,
            probeResults = if (urlsChanged) emptyMap() else current.probeResults,
            testBanner = if (urlsChanged) null else current.testBanner,
        )
    }

    /** Updates the global connection mode (`Prefer Custom` / `Only Use Custom` / `Automatic (plex.tv)`). */
    fun setGlobalMode(mode: PlexCustomAddressMode) {
        if (mode == _state.value.globalMode && latestGlobalMode == mode) return
        scope.launch {
            guardedWrite {
                settings.set(AppSettings.plexCustomAddressMode, mode)
            }
        }
    }

    /** Live validation for the Add/Edit URL field; returns null while valid or empty. */
    fun checkAddressInput(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val (valid, invalid) = PlexCustomAddresses.parseAddressEntries(trimmed)
        return if (invalid.isNotEmpty() || valid.isEmpty()) T.settings.plexServerAddressInvalid else null
    }

    /**
     * Validates and appends one or more addresses (comma/newline separated) to the current server.
     * Leaves the global connection mode unchanged so other servers are not unexpectedly altered.
     */
    fun addAddress(raw: String): String? {
        val target = _state.value.server ?: return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return T.settings.plexServerAddressInvalid
        val (parsed, invalid) = PlexCustomAddresses.parseAddressEntries(trimmed)
        if (invalid.isNotEmpty() || parsed.isEmpty()) return T.settings.plexServerAddressInvalid

        val currentVisible = _state.value.urls
        if (parsed.all { candidate -> currentVisible.any { sameEndpointUrl(it, candidate) } }) {
            return T.settings.plexServerAddressDuplicate
        }

        mutateUrls(target) { existing ->
            val toAdd = parsed.filter { candidate -> existing.none { sameEndpointUrl(it, candidate) } }
            existing + toAdd
        }
        return null
    }

    /**
     * Replaces the entry at [index] with [raw]. Submitting blank text removes the entry.
     * Returns an inline validation error message, or null when accepted.
     */
    fun editAddress(index: Int, raw: String): String? {
        val target = _state.value.server ?: return null
        val snapshotUrls = _state.value.urls
        if (index !in snapshotUrls.indices) return null
        val originalUrl = snapshotUrls[index]

        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            removeAddress(index)
            return null
        }

        val (parsed, invalid) = PlexCustomAddresses.parseAddressEntries(trimmed)
        if (invalid.isNotEmpty() || parsed.isEmpty()) return T.settings.plexServerAddressInvalid

        val others = snapshotUrls.filterIndexed { i, _ -> i != index }
        val dedupedReplacement = parsed.filter { candidate -> others.none { sameEndpointUrl(it, candidate) } }
        if (dedupedReplacement.isEmpty()) return T.settings.plexServerAddressDuplicate

        mutateUrls(target) { existing ->
            val idx = existing.indexOfFirst { sameEndpointUrl(it, originalUrl) }
                .takeIf { it >= 0 } ?: return@mutateUrls existing
            val otherExisting = existing.filterIndexed { i, _ -> i != idx }
            val safeReplacement = parsed.filter { candidate -> otherExisting.none { sameEndpointUrl(it, candidate) } }
            if (safeReplacement.isEmpty()) {
                existing
            } else {
                buildList {
                    for (i in existing.indices) {
                        if (i == idx) addAll(safeReplacement) else add(existing[i])
                    }
                }
            }
        }
        return null
    }

    /** Removes the address at [index]. */
    fun removeAddress(index: Int) {
        val target = _state.value.server ?: return
        val snapshotUrls = _state.value.urls
        if (index !in snapshotUrls.indices) return
        val urlToRemove = snapshotUrls[index]
        mutateUrls(target) { existing ->
            val idx = existing.indexOfFirst { sameEndpointUrl(it, urlToRemove) }
            if (idx >= 0) existing.filterIndexed { i, _ -> i != idx } else existing
        }
    }

    /** Moves an address from [fromIndex] to [toIndex] so the user can control preferred try order. */
    fun moveAddress(fromIndex: Int, toIndex: Int) {
        val target = _state.value.server ?: return
        val snapshotUrls = _state.value.urls
        if (fromIndex !in snapshotUrls.indices || toIndex !in snapshotUrls.indices || fromIndex == toIndex) return
        val movingUrl = snapshotUrls[fromIndex]
        val delta = toIndex - fromIndex
        mutateUrls(target) { existing ->
            val idx = existing.indexOfFirst { sameEndpointUrl(it, movingUrl) }
            val dest = (idx + delta).coerceIn(0, existing.lastIndex)
            if (idx < 0 || idx == dest) return@mutateUrls existing
            val mutable = existing.toMutableList()
            val moved = mutable.removeAt(idx)
            mutable.add(dest, moved)
            mutable.toList()
        }
    }

    /** Removes all custom addresses for this server, returning it to automatic plex.tv discovery. */
    fun resetToAutomatic() {
        val target = _state.value.server ?: return
        testJob?.cancel()
        testJob = null
        if (_state.value.testing) _state.value = _state.value.copy(testing = false)
        mutateUrls(target) { emptyList() }
    }

    /** Probes every configured custom address for this server and publishes per-URL and summary outcomes. */
    fun testAddresses() {
        val target = _state.value.server ?: return
        val urls = _state.value.urls
        if (urls.isEmpty() || _state.value.testing) return
        testJob?.cancel()
        _state.value = _state.value.copy(testing = true, testBanner = null)
        lateinit var currentJob: Job
        currentJob = scope.launch {
            try {
                val summary = session.testPlexServerAddresses(target.serverId, urls)
                if (_state.value.urls != urls) return@launch
                val resultMap = summary.results.associateBy { it.url }
                val fastest = summary.fastestReachable
                val wrongServer = summary.results.firstOrNull { it.status == PlexAddressProbeStatus.WRONG_SERVER }
                val banner = when {
                    fastest != null && urls.size == 1 -> PlexTestBanner(
                        kind = PlexTestBannerKind.SUCCESS,
                        message = T.settings.plexServerTestSuccessSingle(fastest.url, (fastest.latencyMs ?: 0L).toString()),
                    )
                    fastest != null -> PlexTestBanner(
                        kind = PlexTestBannerKind.SUCCESS,
                        message = T.settings.plexServerTestSuccessMultiple(
                            summary.reachableCount.toString(),
                            urls.size.toString(),
                            fastest.url,
                            (fastest.latencyMs ?: 0L).toString(),
                        ),
                    )
                    wrongServer != null -> PlexTestBanner(
                        kind = PlexTestBannerKind.WARNING,
                        message = T.settings.plexServerTestWrongServer(wrongServer.url),
                    )
                    else -> PlexTestBanner(
                        kind = PlexTestBannerKind.FAILURE,
                        message = T.settings.plexServerTestFailed(target.name),
                    )
                }
                _state.value = _state.value.copy(
                    testing = false,
                    probeResults = resultMap,
                    testBanner = banner,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Failed to test custom Plex server addresses for ${target.serverId}" }
                if (_state.value.urls != urls) return@launch
                _state.value = _state.value.copy(
                    testing = false,
                    testBanner = PlexTestBanner(
                        kind = PlexTestBannerKind.FAILURE,
                        message = T.settings.plexServerTestFailed(target.name),
                    ),
                )
            } finally {
                if (testJob === currentJob) {
                    testJob = null
                    if (_state.value.testing) _state.value = _state.value.copy(testing = false)
                }
            }
        }
        testJob = currentJob
    }

    /** Reconnects this server (or all Plex servers when on the list page) immediately. */
    fun reconnect() {
        if (_state.value.reconnecting) return
        val targetId = _state.value.server?.serverId
        _state.value = _state.value.copy(reconnecting = true)
        scope.launch {
            try {
                if (targetId != null) {
                    session.reconnectServer(targetId)
                } else {
                    session.reconnectServers()
                }
                _messages.tryEmit(SettingsEvent.Message(T.settings.serversReconnected))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Failed to reconnect Plex server(s)" }
                session.notifyError(T.settings.reconnectServersFailed)
            } finally {
                _state.value = _state.value.copy(reconnecting = false)
            }
        }
    }

    private fun mutateUrls(
        target: ServerEndpointSummary,
        transform: (List<String>) -> List<String>,
    ) {
        scope.launch {
            guardedWrite {
                val idKey = target.serverId.trim().lowercase()
                val nameKey = target.name.trim().lowercase()
                settings.update(AppSettings.plexServerAddressConfigs) { currentConfigs ->
                    val existing = PlexCustomAddresses.resolve(currentConfigs, null, target.name, target.serverId).urls
                    val nextUrls = transform(existing)
                    val updatedConfigs = LinkedHashMap<String, PlexServerAddressConfig>()
                    for ((k, v) in currentConfigs) {
                        val normalized = k.trim().lowercase()
                        if (normalized != idKey && normalized != nameKey) updatedConfigs[k] = v
                    }
                    if (nextUrls.isNotEmpty()) {
                        updatedConfigs[idKey] = PlexServerAddressConfig(urls = nextUrls)
                    }
                    updatedConfigs
                }
            }
        }
    }

    private suspend fun guardedWrite(block: suspend () -> Unit) {
        try {
            writeLock.withLock { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, e) { "Failed to save Plex server address settings" }
            session.notifyError(T.settings.saveFailed)
        }
    }

    fun release() {
        testJob?.cancel()
        scope.cancel()
    }

    private companion object {
        const val TAG = "PlexServerAddresses"
    }
}
