package com.edde746.plezy.servers

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class HiddenLibrariesState(
    /** Global keys of the hidden libraries. */
    val hiddenLibraryKeys: Set<String> = emptySet(),
    val isInitialized: Boolean = false,
)

/**
 * The hidden libraries of one profile ([profileId], or the active profile when null), shared by every screen. Loads
 * eagerly on construction. A change for another profile than the one held is made to that profile's stored set alone.
 */
class HiddenLibrariesStore(
    private val preferences: LibraryPreferences,
    val profileId: String? = null,
    scope: CoroutineScope,
    /** The profile active now, read by each load when [profileId] is null. */
    private val activeProfileId: () -> String? = { null },
) {
    private val _state = MutableStateFlow(HiddenLibrariesState())
    val state: StateFlow<HiddenLibrariesState> = _state.asStateFlow()

    private var closed = false

    /** The profile whose set [state] holds; null: whichever the stored active profile was. */
    private var loadedFor: String? = profileId

    /** One read or change of the stored set at a time: each change is made to what the one before it left. */
    private val storage = Mutex()

    private val initJob = scope.launch { refresh() }

    val isInitialized: Boolean get() = _state.value.isInitialized
    val hiddenLibraryKeys: Set<String> get() = _state.value.hiddenLibraryKeys

    /** Suspends until the first load from storage finished. */
    suspend fun ensureInitialized() = initJob.join()

    suspend fun hideLibrary(libraryKey: String, profileId: String? = null) = setLibraryHidden(libraryKey, true, profileId)

    suspend fun unhideLibrary(libraryKey: String, profileId: String? = null) = setLibraryHidden(libraryKey, false, profileId)

    /**
     * Persists the new hidden set of [profileId] (null: the profile held) and returns it; the held profile's is
     * published too.
     */
    suspend fun setLibraryHidden(libraryKey: String, hidden: Boolean, profileId: String? = null): Set<String> {
        ensureInitialized()
        return storage.withLock {
            val target = profileId ?: loadedFor
            val held = target == loadedFor
            val current = if (held) hiddenLibraryKeys else preferences.hiddenLibraries(target)
            if (closed || (libraryKey in current) == hidden) return@withLock current
            val next = if (hidden) current + libraryKey else current - libraryKey
            preferences.setHiddenLibraries(next, target)
            if (held && !closed) _state.value = HiddenLibrariesState(next, isInitialized = true)
            next
        }
    }

    /** Re-reads the hidden set from storage. */
    suspend fun refresh() {
        storage.withLock {
            val id = profileId ?: activeProfileId()
            val keys = preferences.hiddenLibraries(id)
            if (closed) return
            loadedFor = id
            _state.value = HiddenLibrariesState(keys, isInitialized = true)
        }
    }

    /** Stops publishing; later calls are no-ops. */
    fun close() {
        closed = true
    }
}
