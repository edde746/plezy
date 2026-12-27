package com.edde746.plezy.presentation.home

import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.settings.RememberedLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Home's library chips ([libraries]) and whether its chip row shows them whole yet ([settled]). */
data class LibraryRow(val libraries: List<LibraryShortcutUi>, val settled: Boolean)

/**
 * The libraries of the profile whose servers are bound ([profileId], [com.edde746.plezy.profiles.ProfileBindState.profileId])
 * as they stand: their shortcuts ([libraryShortcuts]), whether the chip row is whole ([shortcutsSettled]), whether the
 * libraries' first load failed (a whole row of no libraries, never kept), and whether the profile's servers have all
 * connected or failed with none online ([offline]: nothing more will answer).
 */
data class LibrariesAnswer(
    val profileId: String?,
    val libraries: List<LibraryShortcutUi>,
    val settled: Boolean,
    val failed: Boolean = false,
    val offline: Boolean = false,
)

/**
 * Home's chip row for the active profile ([state]): its servers' answer once it is whole, else the row they answered the
 * last time, kept per profile across launches ([load], [save]). So a launch on a stored session shows the chips, and
 * the loading shelves in their rows' shapes ([homeLoadingShelves]), from Home's first frame, and the row changes only
 * when the libraries really changed. A profile with neither is unsettled until its servers answer, or until none of
 * them is online: its row then shows as it stands, and isn't kept. An answer is kept under the profile it is for
 * ([LibrariesAnswer.profileId]) and shows only for that one: the active profile changes before its servers do.
 */
class KnownLibraryRow(
    private val activeProfileId: StateFlow<String?>,
    private val answer: StateFlow<LibrariesAnswer>,
    private val load: suspend (profileId: String) -> List<LibraryShortcutUi>?,
    private val save: suspend (profileId: String, libraries: List<LibraryShortcutUi>) -> Unit,
    scope: CoroutineScope,
) {
    /** What [profileId]'s servers answered the last time; [libraries] null when they never have. */
    private data class Remembered(val profileId: String, val libraries: List<LibraryShortcutUi>?)

    /** The active profile's record once read ([load]) or answered; another profile's while the active one's is read. */
    private val remembered = MutableStateFlow<Remembered?>(null)

    val state: StateFlow<LibraryRow> =
        combine(activeProfileId, answer, remembered, ::row)
            .stateIn(scope, SharingStarted.Eagerly, row(activeProfileId.value, answer.value, remembered.value))

    init {
        scope.launch {
            activeProfileId.filterNotNull().distinctUntilChanged().collectLatest { id ->
                if (remembered.value?.profileId == id) return@collectLatest
                val stored = load(id)
                // An answer that came in during the read is newer than the record.
                if (remembered.value?.profileId != id) remembered.value = Remembered(id, stored)
            }
        }
        scope.launch {
            // A profile without a server online keeps no row: what it would keep says nothing of its libraries.
            answer.map { answer -> answer.profileId?.takeIf { answer.settled && !answer.failed && !answer.offline }?.let { it to answer.libraries } }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { (id, libraries) ->
                    val kept = Remembered(id, libraries)
                    if (remembered.value == kept) return@collect
                    if (id == activeProfileId.value) remembered.value = kept
                    save(id, libraries)
                }
        }
    }

    /** Returns once the active profile's row is known as well as it can be before Home shows: its record read, or answered. */
    suspend fun awaitKnown() {
        combine(activeProfileId, answer, remembered) { id, answer, remembered ->
            id == null || answer.settled && answer.profileId == id || remembered?.profileId == id
        }.first { it }
    }

    private fun row(profileId: String?, answer: LibrariesAnswer, remembered: Remembered?): LibraryRow {
        val own = answer.profileId == profileId
        if (own && answer.settled) return LibraryRow(answer.libraries, settled = true)
        remembered?.takeIf { it.profileId == profileId }?.libraries?.let { return LibraryRow(it, settled = true) }
        if (!own) return LibraryRow(emptyList(), settled = false)
        return LibraryRow(answer.libraries, settled = answer.offline)
    }
}

/** [this] as kept across launches ([com.edde746.plezy.settings.ProfileSettings.homeLibraryRow]). */
fun LibraryShortcutUi.remembered(): RememberedLibrary = RememberedLibrary(globalKey, title, serverName, kind.id, backend.id)

/** The shortcut kept as [this]. */
fun RememberedLibrary.shortcut(): LibraryShortcutUi =
    LibraryShortcutUi(key, title, server, MediaKind.fromString(kind), BackendKind.fromString(backend))
