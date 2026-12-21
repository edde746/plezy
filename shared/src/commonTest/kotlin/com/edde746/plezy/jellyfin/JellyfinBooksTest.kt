package com.edde746.plezy.jellyfin

import com.edde746.plezy.books.BookDownloadDenied
import com.edde746.plezy.model.BookFormat
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.bookFormat
import com.edde746.plezy.model.isBookFolder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class JellyfinBooksTest {
    @Test
    fun shelfIsDirectButDiscoveryIncludesNestedBooks() = runTest {
        val server = JellyfinTestServer { request ->
            val rows = if (request.query["Recursive"] == "false") {
                """{"Id":"sub","Type":"Folder","ChildCount":6}"""
            } else {
                """{"Id":"book","Type":"Book","Path":"shelf/one.CBZ","RunTimeTicks":470000,"UserData":{"PlaybackPositionTicks":40000}}"""
            }
            FakeResponse(body = """{"Items":[$rows],"TotalRecordCount":1}""")
        }
        val hubs = JellyfinHubs(server.core()) { emptyList() }
        val folder = hubs.fetchMoreHubItemsPage("library.root.shelf", 0, 40).items.single()
        assertTrue(folder.isBookFolder)
        assertEquals(6, folder.childCount)
        assertEquals("Folder,Book", server.single("/Items").query["IncludeItemTypes"])
        val rows = hubs.fetchLibraryHubs("root", "Books", libraryKind = MediaKind.BOOK)
        assertEquals(listOf("library.root.reading", "library.root.newbooks"), rows.map { it.id })
        val book = rows.first().items.single()
        assertEquals(BookFormat.CBZ, book.bookFormat)
        assertFalse(book.kind.isPlayable)
        assertEquals(4L, book.viewOffsetMs)
        assertEquals(47L, book.durationMs)
        assertTrue(server.requests.all { it.path == "/Items" && it.query["ParentId"] == "root" })
        assertTrue(server.requests.any { it.query["Filters"] == "IsResumable" })
    }

    @Test
    fun rangesAreAuthenticatedExactAndBounded() = runTest {
        val server = JellyfinTestServer { FakeResponse(206, bytes = byteArrayOf(1, 2), contentRange = "bytes 8-9/10") }
        val books = JellyfinBooks(server.core(), server.http)
        val file = books.source("item")
        val suffix = file.range(null, 2)!!
        assertEquals(10, suffix.total)
        assertContentEquals(byteArrayOf(1, 2), suffix.bytes)
        val request = server.single("/Items/item/Download")
        assertEquals("bytes=-2", request.headers["Range"])
        assertTrue(request.headers.keys.any { it.equals("Authorization", true) || it.equals("X-Emby-Authorization", true) })
        assertFailsWith<IllegalArgumentException> { file.range(0, 2) }
        server.handler = { FakeResponse(206, bytes = byteArrayOf(1, 2, 3), contentRange = "bytes 8-9/10") }
        assertFailsWith<IllegalArgumentException> { file.range(8, 2) }
        server.handler = { FakeResponse(200, bytes = byteArrayOf(1, 2, 3)) }
        assertNull(file.range(null, 2))
        server.handler = { FakeResponse(403) }
        assertFailsWith<BookDownloadDenied> { file.range(null, 2) }
        books.close()
    }
}
