package com.edde746.plezy.presentation.home

import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.layout.CardShape
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KnownLibraryRowTest {
    private val videos = LibraryShortcutUi("server_1:videos", "Home Videos", null, MediaKind.CLIP, BackendKind.JELLYFIN)
    private val movies = LibraryShortcutUi("server_1:movies", "Movies", null, MediaKind.MOVIE, BackendKind.JELLYFIN)
    private val music = LibraryShortcutUi("server_1:music", "Music", null, MediaKind.ARTIST, BackendKind.JELLYFIN)

    private class Known(
        scope: TestScope,
        stored: Map<String, List<LibraryShortcutUi>>,
        profile: String? = "kids",
        read: CompletableDeferred<Unit>? = null,
    ) {
        val records = stored.mapValues { (_, row) -> row.map { it.remembered() } }.toMutableMap()
        val profile = MutableStateFlow(profile)
        val answer = MutableStateFlow(LibrariesAnswer("kids", emptyList(), settled = false))
        val known = KnownLibraryRow(
            this.profile,
            answer,
            load = { id -> read?.await(); records[id]?.map { it.shortcut() } },
            save = { id, libraries -> records[id] = libraries.map { it.remembered() } },
            scope = CoroutineScope(scope.backgroundScope.coroutineContext + UnconfinedTestDispatcher(scope.testScheduler)),
        )
        val row: LibraryRow get() = known.state.value
        val kept: List<LibraryShortcutUi>? get() = records[profile.value]?.map { it.shortcut() }
    }

    @Test
    fun `the row the servers answered last time shows whole before they answer`() = runTest {
        val known = Known(this, mapOf("kids" to listOf(videos, movies)))
        runCurrent()
        assertEquals(LibraryRow(listOf(videos, movies), settled = true), known.row)
        assertEquals(listOf(CardShape.WIDE, CardShape.POSTER, CardShape.POSTER), homeLoadingShelves(known.row.libraries))
    }

    @Test
    fun `a profile its servers never answered for is unsettled until they do and their answer is kept`() = runTest {
        val known = Known(this, emptyMap())
        known.answer.value = LibrariesAnswer("kids", listOf(videos), settled = false)
        runCurrent()
        assertFalse(known.row.settled)

        known.answer.value = LibrariesAnswer("kids", listOf(videos, music), settled = true)
        runCurrent()
        assertEquals(LibraryRow(listOf(videos, music), settled = true), known.row)
        assertEquals(listOf(videos, music), known.kept)
    }

    @Test
    fun `an answer that changed replaces the row kept and a rebind shows it until they answer again`() = runTest {
        val known = Known(this, mapOf("kids" to listOf(videos, movies)))
        known.answer.value = LibrariesAnswer("kids", listOf(movies), settled = true)
        runCurrent()
        assertEquals(LibraryRow(listOf(movies), settled = true), known.row)
        assertEquals(listOf(movies), known.kept)

        known.answer.value = LibrariesAnswer("kids", emptyList(), settled = false)
        runCurrent()
        assertEquals(LibraryRow(listOf(movies), settled = true), known.row)
    }

    @Test
    fun `a failed load shows no library chips and keeps the row kept`() = runTest {
        val known = Known(this, mapOf("kids" to listOf(videos)))
        known.answer.value = LibrariesAnswer("kids", emptyList(), settled = true, failed = true)
        runCurrent()
        assertEquals(LibraryRow(emptyList(), settled = true), known.row)
        assertEquals(listOf(videos), known.kept)
    }

    @Test
    fun `with no server online the row shows as it stands and is not kept`() = runTest {
        val known = Known(this, emptyMap())
        known.answer.value = LibrariesAnswer("kids", emptyList(), settled = false, offline = true)
        runCurrent()
        assertEquals(LibraryRow(emptyList(), settled = true), known.row)
        assertEquals(null, known.kept)
    }

    @Test
    fun `with no server online the row answered last time stays`() = runTest {
        val known = Known(this, mapOf("kids" to listOf(videos)))
        known.answer.value = LibrariesAnswer("kids", emptyList(), settled = false, offline = true)
        runCurrent()
        assertEquals(LibraryRow(listOf(videos), settled = true), known.row)
        assertEquals(listOf(videos), known.kept)
    }

    @Test
    fun `each profile has its own row`() = runTest {
        val known = Known(this, mapOf("kids" to listOf(videos), "adults" to listOf(movies, music)))
        runCurrent()
        known.profile.value = "adults"
        runCurrent()
        assertEquals(LibraryRow(listOf(movies, music), settled = true), known.row)
    }

    @Test
    fun `the last profiles answer is neither shown nor kept for the next one before its servers answer`() = runTest {
        val known = Known(this, emptyMap())
        known.answer.value = LibrariesAnswer("kids", listOf(videos, music), settled = true)
        runCurrent()

        // The active profile changes before its servers do.
        known.profile.value = "guest"
        runCurrent()
        assertEquals(LibraryRow(emptyList(), settled = false), known.row)
        assertEquals(null, known.kept)

        known.answer.value = LibrariesAnswer("guest", emptyList(), settled = false, offline = true)
        runCurrent()
        assertEquals(LibraryRow(emptyList(), settled = true), known.row)
        assertEquals(null, known.kept)
        assertEquals(listOf(videos, music), known.records["kids"]?.map { it.shortcut() })
    }

    @Test
    fun `the row is known once the profiles record is read even when it has none`() = runTest {
        val read = CompletableDeferred<Unit>()
        val known = Known(this, emptyMap(), read = read)
        val waiting = async { known.known.awaitKnown() }
        runCurrent()
        assertFalse(waiting.isCompleted)

        read.complete(Unit)
        runCurrent()
        assertTrue(waiting.isCompleted)
        assertFalse(known.row.settled)
    }
}
