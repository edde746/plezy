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
    /** Global keys of libraries pinned directly under Home in the sidebar, in pinned order. */
    val pinnedLibraryKeys: List<String> = emptyList(),
    val isInitialized: Boolean = false,
)

/**
 * The hidden libraries of one profile ([profileId], or the active profile when null), shared by every screen. Loads
 * eagerly on construction.
 */
class HiddenLibrariesStore(
    private val preferences: LibraryPreferences,
    val profileId: String? = null,
    scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(HiddenLibrariesState())
    val state: StateFlow<HiddenLibrariesState> = _state.asStateFlow()

    private val writeLock = Mutex()
    private var closed = false

    private val initJob = scope.launch { refresh() }

    val isInitialized: Boolean get() = _state.value.isInitialized
    val hiddenLibraryKeys: Set<String> get() = _state.value.hiddenLibraryKeys
    val pinnedLibraryKeys: List<String> get() = _state.value.pinnedLibraryKeys

    /** Suspends until the first load from storage finished. */
    suspend fun ensureInitialized() = initJob.join()

    suspend fun hideLibrary(libraryKey: String, checkCurrent: (() -> Unit)? = null) =
        setLibraryHidden(libraryKey, true, checkCurrent)

    suspend fun unhideLibrary(libraryKey: String, checkCurrent: (() -> Unit)? = null) =
        setLibraryHidden(libraryKey, false, checkCurrent)

    /**
     * Persists the new set, then publishes it. [checkCurrent] runs before and after persisting and throws to abort
     * when the profile changed meanwhile.
     */
    suspend fun setLibraryHidden(libraryKey: String, hidden: Boolean, checkCurrent: (() -> Unit)? = null) {
        ensureInitialized()
        writeLock.withLock {
            if (closed) return
            checkCurrent?.invoke()
            val current = hiddenLibraryKeys
            val currentPinned = pinnedLibraryKeys
            if ((libraryKey in current) == hidden) return
            val next = if (hidden) current + libraryKey else current - libraryKey
            val nextPinned = if (hidden) currentPinned.filterNot { it == libraryKey } else currentPinned
            preferences.setHiddenLibraries(next, profileId)
            if (nextPinned != currentPinned) preferences.setPinnedLibraries(nextPinned, profileId)
            if (closed) return
            checkCurrent?.invoke()
            _state.value = HiddenLibrariesState(next, nextPinned, isInitialized = true)
        }
    }

    /** Pins or unpins [libraryKey] directly under Home in the sidebar. Pinning a hidden library also unhides it. */
    suspend fun setLibraryPinned(libraryKey: String, pinned: Boolean, checkCurrent: (() -> Unit)? = null) {
        ensureInitialized()
        writeLock.withLock {
            setLibraryPinnedLocked(libraryKey, pinned, checkCurrent)
        }
    }

    /** Atomically toggles whether [libraryKey] is pinned and returns the resulting pinned state. */
    suspend fun toggleLibraryPinned(libraryKey: String, checkCurrent: (() -> Unit)? = null): Boolean {
        ensureInitialized()
        return writeLock.withLock {
            val nextPinned = libraryKey !in pinnedLibraryKeys
            setLibraryPinnedLocked(libraryKey, nextPinned, checkCurrent)
            libraryKey in pinnedLibraryKeys
        }
    }

    private suspend fun setLibraryPinnedLocked(libraryKey: String, pinned: Boolean, checkCurrent: (() -> Unit)?) {
        if (closed) return
        checkCurrent?.invoke()
        val currentPinned = pinnedLibraryKeys
        val alreadyPinned = libraryKey in currentPinned
        if (alreadyPinned == pinned) return
        val nextPinned = if (pinned) currentPinned + libraryKey else currentPinned.filterNot { it == libraryKey }
        val currentHidden = hiddenLibraryKeys
        val nextHidden = if (pinned) currentHidden - libraryKey else currentHidden
        preferences.setPinnedLibraries(nextPinned, profileId)
        if (nextHidden != currentHidden) preferences.setHiddenLibraries(nextHidden, profileId)
        if (closed) return
        checkCurrent?.invoke()
        _state.value = HiddenLibrariesState(nextHidden, nextPinned, isInitialized = true)
    }

    /** Re-reads the hidden and pinned sets from storage, dropping any hidden libraries from pinned. */
    suspend fun refresh() {
        writeLock.withLock {
            val keys = preferences.hiddenLibraries(profileId)
            val pinned = preferences.pinnedLibraries(profileId).filterNot { it in keys }
            if (closed) return
            _state.value = HiddenLibrariesState(keys, pinned, isInitialized = true)
        }
    }

    /** Stops publishing; later calls are no-ops. */
    fun close() {
        closed = true
    }
}
