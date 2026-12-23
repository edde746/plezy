package com.edde746.plezy.downloads

import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.CANCELLED
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.COMPLETED
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.DOWNLOADING
import com.edde746.plezy.data.downloads.storedName
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaChapter
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.PlaybackExtras
import com.edde746.plezy.model.ServerId
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Cache-only playback extras per rating key; a network fetch is counted and refused. */
internal class ChapterExtrasBackend(private val cachedExtras: Map<String, PlaybackExtras>) : FakeMediaBackend("srv", BackendKind.PLEX) {
    var networkFetchCount = 0

    override suspend fun fetchPlaybackExtras(itemId: String, introPattern: String?, creditsPattern: String?, forceChapterFallback: Boolean, forceRefresh: Boolean): PlaybackExtras {
        networkFetchCount++
        throw IllegalStateException("deletion reference scan must stay cache-only")
    }

    override suspend fun fetchPlaybackExtrasFromCacheOnly(itemId: String, introPattern: String?, creditsPattern: String?, forceChapterFallback: Boolean): PlaybackExtras? =
        cachedExtras[itemId]
}

class DownloadManagerServiceDeletionTest {
    private var harness: DmsHarness? = null

    @AfterTest
    fun close() {
        harness?.close()
    }

    private suspend fun newHarness(saf: Boolean = false): DmsHarness {
        harness?.close()
        return DmsHarness.create(if (saf) DocumentTreeFake.ROOT_URI else null).also { harness = it }
    }

    @Test
    fun `missing video still removes partial and subtitle sidecars`() = runTest {
        val h = newHarness()
        val videoPath = LocalPath.join(h.root.support, "downloads", "srv", "item-1", "video.mkv")
        writeFile("$videoPath.part", "partial")
        val subtitles = h.storage.sidecarSubtitlesDirectoryPath(videoPath)
        writeFile(LocalPath.join(subtitles, "1.srt"), "subtitle")
        h.data.insertDownload("srv", "item-1", status = COMPLETED)
        h.library.updateVideoFilePath("srv:item-1", videoPath)
        val manager = h.manager()

        manager.deleteDownload("srv:item-1")

        assertFalse(exists("$videoPath.part"))
        assertFalse(exists(subtitles))
        assertNull(h.library.getDownloadedMedia("srv:item-1"))
    }

    @Test
    fun `deleting one track keeps the shared album folder and the last track clears it`() = runTest {
        val h = newHarness()
        suspend fun seedTrack(id: String, title: String, index: Int): String {
            val track = testMediaItem(id, MediaKind.TRACK, "srv", title = title, grandparentTitle = "Artist", parentTitle = "Album", index = index)
            val audioPath = h.storage.getTrackAudioPath(track, "mp3")
            writeFile(audioPath, "audio")
            h.putPlexMetadata("srv", id, plexFields("ratingKey" to id, "type" to "track", "title" to title, "grandparentTitle" to "Artist", "parentTitle" to "Album", "index" to index))
            h.data.insertDownload("srv", id, type = "track", status = COMPLETED)
            h.library.updateVideoFilePath("srv:$id", h.storage.toRelativePath(audioPath))
            return audioPath
        }
        val first = seedTrack("track-1", "One", 1)
        val second = seedTrack("track-2", "Two", 2)
        val albumDir = LocalPath.dirname(first)
        assertEquals(albumDir, LocalPath.dirname(second), "both tracks share one album folder")
        val manager = h.manager()

        manager.deleteDownload("srv:track-1")

        assertFalse(exists(first))
        assertTrue(exists(second), "the sibling track survives")
        assertTrue(exists(albumDir), "the shared album folder survives")

        manager.deleteDownload("srv:track-2")

        assertFalse(exists(second))
        assertFalse(exists(albumDir), "the empty album folder goes")
        assertFalse(exists(LocalPath.dirname(albumDir)), "the empty artist folder goes")
        assertTrue(exists(h.storage.getDownloadsDirectory()), "the downloads root stays")
    }

    private data class DeletionResult(
        val rowDeleted: Boolean,
        val cacheDeleted: Boolean,
        val videoDeleted: Boolean,
        val thumbnailDeleted: Boolean,
        val subtitlesDeleted: Boolean,
        val progressItems: List<Int>,
        val failed: Boolean,
    )

    private suspend fun runEpisodeDeletion(saf: Boolean, failVideoDeletion: Boolean = false): DeletionResult {
        val h = newHarness(saf)
        val globalKey = "srv:episode-1"
        val episode = testMediaItem(
            "episode-1", MediaKind.EPISODE, "srv", title = "Pilot", parentId = "season-1", parentIndex = 1, grandparentId = "show-1",
            grandparentTitle = "Show", index = 1,
        )
        h.putPlexMetadata(
            "srv",
            "episode-1",
            plexFields(
                "ratingKey" to "episode-1", "type" to "episode", "title" to "Pilot", "parentRatingKey" to "season-1", "parentIndex" to 1,
                "grandparentRatingKey" to "show-1", "grandparentTitle" to "Show", "index" to 1,
            ),
        )
        h.putPlexMetadata("srv", "show-1", plexFields("ratingKey" to "show-1", "type" to "show", "title" to "Show", "year" to 2000))
        h.data.insertDownload("srv", "episode-1", type = "episode", status = COMPLETED, parentRatingKey = "season-1", grandparentRatingKey = "show-1")
        val safVideoUri = "content://episode-1.mkv"
        val filesystemVideoPath = h.storage.getEpisodeVideoPath(episode, "mkv", 2000)
        if (!saf) writeFile(filesystemVideoPath, "video")
        h.library.updateVideoFilePath(globalKey, if (saf) safVideoUri else filesystemVideoPath)
        val thumbnail = "${LocalPath.withoutExtension(filesystemVideoPath)}.jpg"
        writeFile(thumbnail, "thumbnail")
        val subtitles = h.storage.sidecarSubtitlesDirectoryPath(filesystemVideoPath)
        writeFile(LocalPath.join(subtitles, "1.srt"), "subtitle")
        val fake = DocumentTreeFake(failDeletes = if (failVideoDeletion) setOf(safVideoUri) else emptySet())
        if (saf) fake.addEpisode(h.storage, episode, safVideoUri, 2000)
        val manager = h.manager(safStorage = fake)
        val progress = EventLog(h.scope, manager.deletionProgressStream)

        val failed = runCatching { manager.deleteDownload(globalKey) }.isFailure
        h.idle()

        return DeletionResult(
            rowDeleted = h.library.getDownloadedMedia(globalKey) == null,
            cacheDeleted = h.plexCache.getMetadata("srv", "episode-1") == null,
            videoDeleted = if (saf) !fake.existsNow(safVideoUri) else !exists(filesystemVideoPath),
            thumbnailDeleted = !exists(thumbnail),
            subtitlesDeleted = !exists(subtitles),
            progressItems = progress.events.map { it.currentItem },
            failed = failed,
        )
    }

    @Test
    fun `filesystem and SAF episode deletion apply the same cleanup policy`() = runTest {
        val filesystem = runEpisodeDeletion(saf = false)
        val saf = runEpisodeDeletion(saf = true)

        assertEquals(filesystem, saf)
        assertEquals(DeletionResult(true, true, true, true, true, listOf(0, 1), failed = false), filesystem)
    }

    @Test
    fun `a refused SAF video deletion fails and keeps the row and cache for a retry`() = runTest {
        val result = runEpisodeDeletion(saf = true, failVideoDeletion = true)

        assertTrue(result.failed)
        assertFalse(result.videoDeleted)
        assertFalse(result.rowDeleted)
        assertFalse(result.cacheDeleted)
    }

    @Test
    fun `cancelling a stacked download deletes the files it already wrote`() = runTest {
        val h = newHarness()
        val first = LocalPath.join(h.root.support, "downloads", "srv", "item-1", "video.mkv")
        val second = LocalPath.join(h.root.support, "downloads", "srv", "item-1", "video - part2.mkv")
        val third = LocalPath.join(h.root.support, "downloads", "srv", "item-1", "video - part3.mkv")
        writeFile(first, "part 1")
        writeFile(second, "part 2")
        writeFile("$third.part", "part 3 so far")
        h.data.insertDownload("srv", "item-1", status = DOWNLOADING)
        h.library.resetDownloadParts("srv:item-1", 2)
        h.library.updateVideoFilePath("srv:item-1", first, stampDownloadedAt = false)
        h.library.updateAdditionalPartPath("srv:item-1", 1, second, stampDownloadedAt = false)
        val manager = h.manager()

        manager.cancelAndRemoveDownload("srv:item-1")

        assertFalse(exists(first))
        assertFalse(exists(second))
        assertNull(h.library.getDownloadedMedia("srv:item-1"))
    }

    private data class ContainerDeletionResult(
        val rowDeleted: Boolean,
        val cacheDeleted: Boolean,
        val directoryDeleted: Boolean,
        val ownVideoDeleted: Boolean,
        val foreignFileKept: Boolean,
    )

    /**
     * Deletes a movie, season or show whose folder holds only what the download owns (a movie: its own video), or with
     * [withForeignFile] also a file it doesn't own.
     */
    private suspend fun runContainerDeletion(kind: MediaKind, saf: Boolean, withForeignFile: Boolean = false): ContainerDeletionResult {
        val h = newHarness(saf)
        val id = "${kind.id}-1"
        val globalKey = "srv:$id"
        val title = when (kind) {
            MediaKind.MOVIE -> "Movie"
            MediaKind.SHOW -> "Show"
            else -> "Season 1"
        }
        val isSeason = kind == MediaKind.SEASON
        val item = testMediaItem(
            id, kind, "srv", title = title, year = 2000, parentId = if (isSeason) "show-1" else null,
            grandparentTitle = if (isSeason) "Show" else null, index = if (isSeason) 1 else null,
        )
        h.putPlexMetadata(
            "srv",
            id,
            if (isSeason) {
                plexFields("ratingKey" to id, "type" to kind.id, "title" to title, "year" to 2000, "parentRatingKey" to "show-1", "grandparentTitle" to "Show", "index" to 1)
            } else {
                plexFields("ratingKey" to id, "type" to kind.id, "title" to title, "year" to 2000)
            },
        )
        h.data.insertDownload("srv", id, type = kind.id, status = COMPLETED)
        val components = when (kind) {
            MediaKind.MOVIE -> h.storage.getMovieSafPathComponents(item)
            MediaKind.SEASON -> h.storage.getSeasonSafPathComponents(item)
            else -> h.storage.getShowSafPathComponents(item)
        }
        val ownsVideo = kind == MediaKind.MOVIE
        val fake = DocumentTreeFake()
        var directory: String? = null
        var ownVideo: String? = null
        var foreignFile: String? = null
        if (saf) {
            fake.addContainer(h.storage, item, withForeignFile)
            if (ownsVideo) h.library.updateVideoFilePath(globalKey, DocumentTreeFake.CONTAINER_VIDEO_URI)
        } else {
            directory = LocalPath.join(h.storage.getDownloadsDirectory(), *components.toTypedArray())
            kotlinx.io.files.SystemFileSystem.createDirectories(kotlinx.io.files.Path(directory))
            if (ownsVideo) {
                ownVideo = h.storage.getMovieVideoPath(item, "mkv")
                writeFile(ownVideo, "video")
                h.library.updateVideoFilePath(globalKey, h.storage.toRelativePath(ownVideo))
            }
            if (withForeignFile) foreignFile = LocalPath.join(directory, "asset.bin").also { writeFile(it, "asset") }
        }
        val manager = h.manager(safStorage = fake)

        manager.deleteDownload(globalKey)

        return ContainerDeletionResult(
            rowDeleted = h.library.getDownloadedMedia(globalKey) == null,
            cacheDeleted = h.plexCache.getMetadata("srv", id) == null,
            directoryDeleted = if (saf) !fake.existsNow(DocumentTreeFake.TARGET_URI) else !exists(directory!!),
            ownVideoDeleted = if (saf) !fake.existsNow(DocumentTreeFake.CONTAINER_VIDEO_URI) else ownVideo == null || !exists(ownVideo),
            foreignFileKept = if (saf) !withForeignFile || fake.existsNow(DocumentTreeFake.ASSET_URI) else foreignFile == null || exists(foreignFile),
        )
    }

    @Test
    fun `movie and season and show deletion agree across filesystem and SAF`() = runTest {
        for (kind in listOf(MediaKind.MOVIE, MediaKind.SEASON, MediaKind.SHOW)) {
            val filesystem = runContainerDeletion(kind, saf = false)
            val saf = runContainerDeletion(kind, saf = true)
            assertEquals(filesystem, saf, "${kind.id} deletion differs by storage backend")
            assertEquals(ContainerDeletionResult(true, true, true, true, true), filesystem, kind.id)
        }
    }

    @Test
    fun `a folder holding files the download does not own is kept with those files`() = runTest {
        for (kind in listOf(MediaKind.MOVIE, MediaKind.SEASON, MediaKind.SHOW)) {
            for (saf in listOf(false, true)) {
                assertEquals(
                    ContainerDeletionResult(true, true, false, true, true),
                    runContainerDeletion(kind, saf, withForeignFile = true),
                    "${kind.id} deletion (saf: $saf) removed what it does not own",
                )
            }
        }
    }

    /**
     * Two same-titled movies from different servers share a folder: deletes the first and reports whether the second's
     * file survived (and the first's went). [legacySharedPath]: both rows record the same title-only file.
     */
    private suspend fun runSameTitleMovieDeletion(saf: Boolean, legacySharedPath: Boolean): Boolean {
        val h = newHarness(saf)
        val copies = listOf("srv-a", "srv-b").map { testMediaItem("movie-1", MediaKind.MOVIE, it, title = "Movie", year = 2000) }
        val fake = DocumentTreeFake()
        val stored = mutableMapOf<String, String>()
        for (copy in copies) {
            h.putPlexMetadata(copy.serverId!!, "movie-1", plexFields("ratingKey" to "movie-1", "type" to "movie", "title" to "Movie", "year" to 2000))
            h.data.insertDownload(copy.serverId!!, "movie-1", status = COMPLETED)
            val fileName = if (legacySharedPath) "Movie (2000).mkv" else h.storage.getMovieSafFileName(copy, "mkv")
            stored[copy.globalKey] = if (saf) {
                fake.addMovieFile(h.storage, copy, fileName)
            } else {
                val file = LocalPath.join(h.storage.getMovieDirectory(copy), fileName)
                writeFile(file, "video")
                h.storage.toRelativePath(file)
            }
            h.library.updateVideoFilePath(copy.globalKey, stored.getValue(copy.globalKey))
        }
        val manager = h.manager(safStorage = fake)

        manager.deleteDownload(copies[0].globalKey)

        fun present(path: String) = if (saf) fake.existsNow(path) else exists(h.storage.ensureAbsolutePath(path))
        val firstGone = h.library.getDownloadedMedia(copies[0].globalKey) == null
        val secondKept = present(stored.getValue(copies[1].globalKey))
        val firstFileGone = legacySharedPath || !present(stored.getValue(copies[0].globalKey))
        return firstGone && secondKept && firstFileGone
    }

    @Test
    fun `deleting one of two same titled movies keeps the other copy`() = runTest {
        for (saf in listOf(false, true)) assertTrue(runSameTitleMovieDeletion(saf, legacySharedPath = false), "saf: $saf")
    }

    @Test
    fun `a title only path recorded by two downloads survives deleting one of them`() = runTest {
        for (saf in listOf(false, true)) assertTrue(runSameTitleMovieDeletion(saf, legacySharedPath = true), "saf: $saf")
    }

    private suspend fun DmsHarness.storeIn(path: String?) {
        data.deviceSettings.setCustomDownloadPath(path)
        storage.refreshCustomPath()
    }

    private val moved = testMediaItem("movie-1", MediaKind.MOVIE, "srv", title = "Movie", year = 2000)

    private suspend fun DmsHarness.seedMoved(storedPath: String) {
        putPlexMetadata("srv", "movie-1", plexFields("ratingKey" to "movie-1", "type" to "movie", "title" to "Movie", "year" to 2000))
        data.insertDownload("srv", "movie-1", status = COMPLETED)
        library.updateVideoFilePath(moved.globalKey, storedPath)
    }

    /** The movie's file and its subtitle under [downloads], as a download there writes them. */
    private fun DmsHarness.movieFiles(downloads: String): List<String> {
        val video = LocalPath.join(downloads, *storage.getMovieSafPathComponents(moved).toTypedArray(), storage.getMovieSafFileName(moved, "mkv"))
        return listOf(video, LocalPath.join(storage.sidecarSubtitlesDirectoryPath(video), "1.srt"))
    }

    @Test
    fun `a download made before the folder changed goes from where it was written and nowhere else`() = runTest {
        for (writtenInApp in listOf(true, false)) {
            val h = newHarness()
            val app = LocalPath.join(h.root.support, "downloads")
            val card = h.root.path("card", "downloads")
            val (own, other) = if (writtenInApp) app to card else card to app
            val item = arrayOf("srv", "movie-1", "subtitles", "mine.srt")
            val kept = h.movieFiles(other) + LocalPath.join(app, *item) + LocalPath.join(card, *item)
            (h.movieFiles(own) + kept).forEach(::writeFile)
            h.storeIn(other.takeIf { writtenInApp })
            h.seedMoved(h.storage.toRelativePath(h.movieFiles(own).first()))

            h.manager().deleteDownload(moved.globalKey)

            assertNull(h.library.getDownloadedMedia(moved.globalKey))
            h.movieFiles(own).forEach { assertFalse(exists(it), it) }
            kept.forEach { assertTrue(exists(it), "$it isn't the download's (written in the app: $writtenInApp)") }
        }
    }

    @Test
    fun `a download in a folder that is gone leaves the same named files elsewhere`() = runTest {
        // Also a folder named as the app's own, and one with the app's whole path below it.
        val folders = listOf<(DmsHarness) -> String>(
            { it.root.path("card", "downloads") },
            { it.root.path("card", LocalPath.basename(it.root.support), "downloads") },
            { it.root.path("card") + LocalPath.join(it.root.support, "downloads") },
        )
        for (folder in folders) {
            val h = newHarness()
            val files = h.movieFiles(LocalPath.join(h.root.support, "downloads"))
            files.forEach(::writeFile)
            val gone = h.movieFiles(folder(h)).first()
            h.seedMoved(gone)

            h.manager().deleteDownload(moved.globalKey)

            assertNull(h.library.getDownloadedMedia(moved.globalKey))
            files.forEach { assertTrue(exists(it), "$it was deleted for $gone") }
        }
    }

    /** Deletes the movie whose task `t1` completed before the row got its file. */
    private suspend fun DmsHarness.deleteCompleted(task: DownloadTask, saf: SafStorageOperations = UnsupportedSafStorage) {
        val downloader = FakeNativeDownloader()
        val manager = manager(downloader = downloader, safStorage = saf)
        start(manager, downloader)
        data.insertDownload("srv", "movie-1", status = DOWNLOADING)
        library.updateBgTaskId(moved.globalKey, task.taskId)
        downloader.records = { listOf(TaskRecord(task, TaskStatus.COMPLETE, 1.0)) }

        manager.cancelAndRemoveDownload(moved.globalKey)

        assertNull(library.getDownloadedMedia(moved.globalKey))
    }

    @Test
    fun `deleting a download takes the file its task completed before the row recorded it`() = runTest {
        val h = newHarness()
        val task = downloadTask("t1", moved.globalKey, directory = "downloads/Movies/Movie (2000)", filename = "Movie.mkv")
        val file = LocalPath.join(h.root.support, task.directory, task.filename)
        writeFile(file)

        h.deleteCompleted(task)

        assertFalse(exists(file))
        assertFalse(exists(LocalPath.dirname(file)), "its emptied folder goes too")
    }

    @Test
    fun `deleting a download takes the document its task completed before the row recorded it`() = runTest {
        val h = newHarness(saf = true)
        val fake = DocumentTreeFake()
        val document = fake.addMovieFile(h.storage, moved, "Movie.mkv")
        val task = documentTask("t1", moved.globalKey, document.substringBeforeLast('/')).copy(filename = "Movie.mkv")

        h.deleteCompleted(task, fake)

        assertFalse(fake.existsNow(document))
    }

    @Test
    fun `cancelling a download whose last file is verified leaves it cancelled`() = runTest {
        val h = newHarness()
        val task = downloadTask("t1", moved.globalKey, filename = "movie.ts")
        writeFile(LocalPath.join(h.root.support, task.directory, task.filename), "not a whole transcode")
        val downloader = FakeNativeDownloader()
        lateinit var manager: DownloadManagerService
        var completing = false
        var cancel: Job? = null
        manager = h.manager({ _, _ ->
            if (completing && cancel == null) cancel = h.scope.launch { manager.cancelDownload(moved.globalKey) }
            null
        }, downloader)
        h.start(manager, downloader)
        h.data.insertDownload("srv", "movie-1", status = DOWNLOADING, transcodeQuality = TranscodeQualityPreset.P720_4MBPS.storedName)
        h.library.updateBgTaskId(moved.globalKey, "t1")
        downloader.records = { listOf(TaskRecord(task, TaskStatus.COMPLETE, 1.0)) }

        completing = true
        h.report(downloader, TaskStatusUpdate(task, TaskStatus.COMPLETE))
        assertNotNull(cancel).join()
        h.idle()

        assertEquals(CANCELLED.code, h.library.getDownloadedMedia(moved.globalKey)?.status)
    }

    @Test
    fun `a document download made before the folder changed takes its subtitles from the app storage alone`() = runTest {
        val h = newHarness(saf = true)
        val card = h.root.path("card", "downloads")
        val subtitle = arrayOf("srv", "movie-1", "subtitles", "9.srt")
        val own = LocalPath.join(h.root.support, "downloads", *subtitle)
        val kept = h.movieFiles(card) + LocalPath.join(card, *subtitle)
        (kept + own).forEach(::writeFile)
        val fake = DocumentTreeFake()
        val document = fake.addMovieFile(h.storage, moved, h.storage.getMovieSafFileName(moved, "mkv"))
        h.seedMoved(document)
        h.storeIn(card)

        h.manager(safStorage = fake).deleteDownload(moved.globalKey)

        assertFalse(fake.existsNow(document))
        assertFalse(exists(own))
        kept.forEach { assertTrue(exists(it), it) }
    }

    private val sharedThumb = "/library/parts/1/indexes/sd/1000"

    /** Deletes movie item-1 beside an optional item-2, the chapter extras scripted per item; reports whether the thumb survived. */
    private suspend fun runChapterThumbnailDeletion(withSibling: Boolean, siblingCached: Boolean, siblingReferencesThumb: Boolean = true): Pair<Boolean, Int> {
        val h = newHarness()
        val serverId = ServerId("srv")
        h.putPlexMetadata("srv", "item-1", plexFields("ratingKey" to "item-1", "type" to "movie", "title" to "Movie"))
        h.data.insertDownload("srv", "item-1", status = COMPLETED)
        if (withSibling) h.data.insertDownload("srv", "item-2", status = COMPLETED)
        val artworkFile = h.storage.getArtworkPathFromThumb(serverId, sharedThumb)
        writeFile(artworkFile, "chapter thumb")
        val client = ChapterExtrasBackend(
            buildMap {
                put("item-1", PlaybackExtras(listOf(MediaChapter(id = 1, thumb = sharedThumb)), emptyList()))
                if (withSibling && siblingCached) {
                    val thumb = if (siblingReferencesThumb) sharedThumb else "/library/parts/2/indexes/sd/2000"
                    put("item-2", PlaybackExtras(listOf(MediaChapter(id = 2, thumb = thumb)), emptyList()))
                }
            },
        )
        val manager = h.manager({ _, _ -> client })

        manager.deleteDownload("srv:item-1")

        return exists(artworkFile) to client.networkFetchCount
    }

    @Test
    fun `chapter thumbnails referenced by a cache resolvable sibling are retained`() = runTest {
        assertEquals(true to 0, runChapterThumbnailDeletion(withSibling = true, siblingCached = true))
    }

    @Test
    fun `chapter thumbnails are retained when a sibling cannot be resolved from cache`() = runTest {
        assertEquals(true to 0, runChapterThumbnailDeletion(withSibling = true, siblingCached = false))
    }

    @Test
    fun `unreferenced chapter thumbnails are deleted without any network fetch`() = runTest {
        assertEquals(false to 0, runChapterThumbnailDeletion(withSibling = false, siblingCached = false))
    }

    @Test
    fun `a cache resolvable sibling with different chapters does not block deletion`() = runTest {
        assertEquals(false to 0, runChapterThumbnailDeletion(withSibling = true, siblingCached = true, siblingReferencesThumb = false))
    }

    /**
     * Deletes season-1 with its episodes ep-1 and ep-2 (ep-2's extras not cached) and reports whether ep-1's unshared
     * chapter thumbnail survived; [withCacheMissSurvivor] adds a row outside the batch whose extras aren't cached.
     */
    private suspend fun runSeasonBatchChapterThumbnailDeletion(withCacheMissSurvivor: Boolean): Pair<Boolean, Int> {
        val h = newHarness()
        val thumb = "/library/parts/1/indexes/sd/1000"
        h.putPlexMetadata("srv", "season-1", plexFields("ratingKey" to "season-1", "type" to "season", "title" to "Season 1", "parentRatingKey" to "show-1", "index" to 1))
        h.data.insertDownload("srv", "season-1", type = "season", status = COMPLETED, parentRatingKey = "show-1")
        for (episode in listOf("ep-1", "ep-2")) {
            h.data.insertDownload("srv", episode, type = "episode", status = COMPLETED, parentRatingKey = "season-1", grandparentRatingKey = "show-1")
        }
        if (withCacheMissSurvivor) h.data.insertDownload("srv", "movie-1", status = COMPLETED)
        val artworkFile = h.storage.getArtworkPathFromThumb(ServerId("srv"), thumb)
        writeFile(artworkFile, "chapter thumb")
        val client = ChapterExtrasBackend(mapOf("ep-1" to PlaybackExtras(listOf(MediaChapter(id = 1, thumb = thumb)), emptyList())))
        val manager = h.manager({ _, _ -> client })

        manager.deleteDownload("srv:season-1")

        return exists(artworkFile) to client.networkFetchCount
    }

    @Test
    fun `batch deletion ignores same batch siblings with missing caches when reference counting`() = runTest {
        assertEquals(false to 0, runSeasonBatchChapterThumbnailDeletion(withCacheMissSurvivor = false), "a sibling deleted in the same batch must not retain")
    }

    @Test
    fun `batch deletion still retains chapter thumbnails for a surviving cache miss row`() = runTest {
        assertEquals(true to 0, runSeasonBatchChapterThumbnailDeletion(withCacheMissSurvivor = true), "a surviving row with unknown references must retain")
    }
}
