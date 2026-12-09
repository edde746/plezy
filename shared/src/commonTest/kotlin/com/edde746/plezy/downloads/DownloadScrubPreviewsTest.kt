package com.edde746.plezy.downloads

import com.edde746.plezy.backend.DownloadScrubPreview
import com.edde746.plezy.backend.ScrubFrame
import com.edde746.plezy.backend.buildBif
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.COMPLETED
import com.edde746.plezy.model.MediaPart
import com.edde746.plezy.model.MediaPartTimeline
import com.edde746.plezy.model.MediaSourceInfo
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.TrickplayInfo
import com.edde746.plezy.playback.source.fileUrl
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class DownloadScrubPreviewsTest {
    private lateinit var harness: DmsHarness
    private val server = ServerId("srv")
    private val globalKey = "srv:item-1"

    /** Every request the server got, and the URLs it answers 500 once each. */
    private val requests = mutableListOf<String>()
    private val failOnce = mutableSetOf<String>()
    private var notFound = false
    private val bif = buildBif(listOf(0L to byteArrayOf(1), 30L to byteArrayOf(2)))

    private val http = DmsHarness.httpClient { request ->
        val url = request.url.toString()
        requests += url
        when {
            notFound -> respond("", HttpStatusCode.NotFound)
            failOnce.remove(url) -> respond("failed", HttpStatusCode.InternalServerError)
            url.endsWith(".bif") -> respond(bif, HttpStatusCode.OK)
            else -> respond("jpeg", HttpStatusCode.OK)
        }
    }

    private val layout = TrickplayInfo(320, 180, 10, 10, 250, 1000, 0)
    private val sheets = DownloadScrubPreview.Sheets(layout, List(3) { "https://example.test/sheet/$it.jpg" })

    @AfterTest
    fun close() = harness.close()

    /** A stored download whose queue row still asks for its artwork, on a server offering [previews]. */
    private suspend fun completed(previews: List<DownloadScrubPreview?>): DownloadManagerService {
        val (h, item) = supplementaryFixture()
        harness = h
        harness.data.insertDownload("srv", "item-1", status = COMPLETED)
        harness.library.updateVideoFilePath(globalKey, "downloads/srv/item-1/video.mp4")
        harness.library.addToQueue(globalKey, 0, downloadSubtitles = false, downloadArtwork = true)
        val client = SupplementaryBackend(item, { error("no resolution expected") })
        client.scrubPreviews = { previews }
        return harness.manager({ _, _ -> client }, http = http)
    }

    private fun directory(partIndex: Int) = harness.storage.getScrubPreviewDirectory(server, "item-1", partIndex)

    private suspend fun saved(mediaInfo: MediaSourceInfo? = null) =
        LibraryDownloadedVideoSource(harness.library, harness.storage, UnsupportedSafStorage).scrubPreview(server, "item-1", mediaInfo)

    private suspend fun pending() = harness.library.getPendingSupplementaryQueueItems()

    @Test
    fun `saved trickplay sheets preview the downloaded copy from its own files`() = runTest {
        val manager = completed(listOf(sheets))

        manager.repairPendingSupplementaryDownloads()

        val tile = assertIs<ScrubFrame.SheetTile>(saved()?.frameAt(150.seconds))
        val sheet = LocalPath.join(directory(0), "1.jpg")
        assertEquals(fileUrl(sheet), tile.sheetUrl)
        assertTrue(exists(sheet))
        assertEquals(listOf(0, 5), listOf(tile.tileColumn, tile.tileRow))
        assertTrue(pending().isEmpty())
    }

    @Test
    fun `a repair fetches only the sheets a failed download left out`() = runTest {
        val manager = completed(listOf(sheets))
        failOnce += sheets.sheetUrls[2]

        manager.repairPendingSupplementaryDownloads()
        assertNull(saved(), "no previews until every sheet is saved")
        assertEquals(1, pending().size)

        requests.clear()
        manager.repairPendingSupplementaryDownloads()
        assertEquals(listOf(sheets.sheetUrls[2]), requests)
        assertIs<ScrubFrame.SheetTile>(saved()?.frameAt(240.seconds))
        assertTrue(pending().isEmpty())
    }

    @Test
    fun `a saved BIF previews its own file of a stacked version`() = runTest {
        // Only the first file is stored, so only its index is fetched.
        val manager = completed(listOf(DownloadScrubPreview.Bif("https://example.test/part/1.bif"), DownloadScrubPreview.Bif("https://example.test/part/2.bif")))

        manager.repairPendingSupplementaryDownloads()

        assertEquals(listOf("https://example.test/part/1.bif"), requests)
        val timeline = MediaPartTimeline.fromParts(listOf(MediaPart("1", durationMs = 60_000), MediaPart("2", durationMs = 60_000)))
        val preview = saved(MediaSourceInfo(videoUrl = "", audioTracks = emptyList(), subtitleTracks = emptyList(), chapters = emptyList(), partTimeline = timeline))
        assertContentEquals(byteArrayOf(2), assertIs<ScrubFrame.Bytes>(preview?.frameAt(45.seconds)).bytes)
        assertNull(preview?.frameAt(90.seconds), "the second file kept no previews")
        assertTrue(pending().isEmpty())
    }

    @Test
    fun `a server without a preview index completes the download without previews`() = runTest {
        val manager = completed(listOf(DownloadScrubPreview.Bif("https://example.test/part/1.bif")))
        notFound = true

        manager.repairPendingSupplementaryDownloads()

        assertNull(saved())
        assertTrue(pending().isEmpty())
    }

    @Test
    fun `deleting a download deletes its scrub previews`() = runTest {
        val manager = completed(listOf(sheets))
        manager.repairPendingSupplementaryDownloads()
        assertTrue(exists(directory(0)))

        manager.deleteDownload(globalKey)

        assertFalse(exists(harness.storage.getScrubPreviewsDirectory(server, "item-1")))
    }
}
