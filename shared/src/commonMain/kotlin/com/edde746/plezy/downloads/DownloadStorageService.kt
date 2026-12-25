package com.edde746.plezy.downloads

import com.edde746.plezy.backend.artworkStorageKey
import com.edde746.plezy.crypto.cryptoProvider
import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.settings.AppSettings
import dev.whyoleg.cryptography.DelicateCryptographyApi
import dev.whyoleg.cryptography.algorithms.MD5
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeString
import kotlin.time.Clock

/** The download storage could not create or reach a directory (permission denied, full volume, revoked grant). */
class DownloadStorageException(message: String, val path: String, cause: Throwable) : Exception(message, cause) {
    override fun toString(): String = "DownloadStorageException: $message (path: $path, cause: $cause)"
}

/**
 * What the download storage takes from the platform.
 *
 * @param baseDirectory the directory download paths inside the app's storage are stored relative to:
 *   [BaseDirectory.APPLICATION_DOCUMENTS] on Android, iPhone and iPad, [BaseDirectory.APPLICATION_SUPPORT] on the Mac,
 *   Windows and Linux.
 * @param baseDirectoryPath [baseDirectory]'s absolute path now. It moves with the app's container (an iOS container
 *   change, Android adoptable storage), so it is read on every use. It equals the earlier releases' directory, so the
 *   relative paths they stored resolve.
 * @param supportsSaf a custom download folder can be a storage-access-framework tree (Android).
 * @param excludeFromBackup marks a directory excluded from device backup, throwing when the system refuses; null where
 *   the app's directories aren't backed up (only iPhone and iPad back up Documents).
 */
class DownloadStoragePlatform(
    val baseDirectory: BaseDirectory,
    val baseDirectoryPath: () -> String,
    val supportsSaf: Boolean,
    val excludeFromBackup: ((String) -> Unit)? = null,
) {
    init {
        require(baseDirectory != BaseDirectory.ROOT) { "Downloads are anchored to the app's documents or support directory" }
    }

    companion object
}

/** Where a [DownloadTask] for a target file goes: [directory] under [baseDirectory] (absolute for [BaseDirectory.ROOT]). */
data class TaskDirectory(val baseDirectory: BaseDirectory, val directory: String)

/** A storage-access-framework target: [fileName] in the directory [components] under the tree. */
data class SafTarget(val components: List<String>, val fileName: String)

/**
 * Where downloads live on this device and what their files are called.
 *
 * The root is `<base>/downloads` ([DownloadStoragePlatform.baseDirectoryPath]), with artwork in `<base>/artwork`. A
 * writable custom folder (setting `custom_download_path` of type `file`) replaces the root, with its artwork in
 * `artwork` beside it when that is writable. On Android the custom folder can be a storage-access-framework tree
 * (type `saf`): [isUsingSaf], [safBaseUri], and the `*SafPathComponents`/`*SafFileName` layout under it.
 *
 * Files are named after the item, plus a tag that is the item's own ([itemTag]):
 * - movie: `Movies/<Title> (<Year>)/<Title> (<Year>) [tag].<ext>`
 * - episode: `TV Shows/<Show> (<Show year>)/Season <NN>/S<NN>E<NN> - <Title> [tag].<ext>`
 * - track: `Music/<Album artist>/<Album>/<NN> - <Title> [tag].<ext>` (`<disc>-<NN>` past disc 1)
 * - anything else: `<serverId>/<itemId>/video.<ext>`
 *
 * A video's subtitles go to `<video without extension>_subs/<stream id>.<ext>`. Paths inside the base directory are
 * stored relative to it ([toRelativePath]); everything else absolute.
 *
 * @param serverAddresses every address a Jellyfin or Emby server is known under; empty for another server.
 */
class DownloadStorageService(
    private val platform: DownloadStoragePlatform,
    private val settings: DeviceSettingsRepository,
    private val fileSystem: FileSystem = SystemFileSystem,
    private val clock: Clock = Clock.System,
    private val serverAddresses: (ServerId) -> List<String> = { emptyList() },
) {
    private var customDownloadPath: String? = null
    private var customPathType: String = PATH_TYPE_FILE
    private var downloadsDirectory: String? = null

    /** The artwork directory resolved last, for synchronous lookups; null before [initialize]. */
    var artworkDirectoryPath: String? = null
        private set

    /** The custom folder is a storage-access-framework tree. */
    val isUsingSaf: Boolean get() = platform.supportsSaf && customPathType == PATH_TYPE_SAF && customDownloadPath != null

    /** The custom folder's tree URI while [isUsingSaf]. */
    val safBaseUri: String? get() = if (isUsingSaf) customDownloadPath else null

    /** The custom download folder when it is a file system path. */
    val customFileRootPath: String? get() = if (customPathType == PATH_TYPE_FILE) customDownloadPath else null

    /** Where relative download paths are anchored for [NativeDownloader] tasks. */
    val baseDirectory: BaseDirectory get() = platform.baseDirectory

    /**
     * Reads the custom folder and resolves the artwork directory. On a platform that excludes downloads from backup it
     * resolves the downloads directory too, which marks it, so downloads made before the exclusion leave the backup
     * now rather than at the next download.
     */
    suspend fun initialize() {
        readCustomPath()
        getArtworkDirectory()
        if (platform.excludeFromBackup != null) getDownloadsDirectory()
    }

    /** Reads the custom folder again after it changed; the roots are resolved anew. */
    suspend fun refreshCustomPath() {
        readCustomPath()
        getArtworkDirectory()
    }

    private suspend fun readCustomPath() {
        customDownloadPath = settings.value(AppSettings.customDownloadPath)
        customPathType = settings.value(AppSettings.customDownloadPathType) ?: PATH_TYPE_FILE
        downloadsDirectory = null
        artworkDirectoryPath = null
    }

    /** The absolute directory relative download paths are anchored to, read fresh (it moves with the app). */
    fun baseAppDirectoryPath(): String = platform.baseDirectoryPath()

    /** Whether files can be written in [directory]: creates it, then writes and deletes `.write_test_<ms>`. */
    fun isDirectoryWritable(directory: String): Boolean = try {
        fileSystem.createDirectories(Path(directory))
        val probe = Path(LocalPath.join(directory, ".write_test_${clock.now().toEpochMilliseconds()}"))
        fileSystem.sink(probe).buffered().use { it.writeString("test") }
        fileSystem.delete(probe)
        true
    } catch (e: IOException) {
        Log.d(TAG, e) { "Directory not writable: $directory" }
        false
    }

    /** The downloads root, created: the custom folder when writable, else `<base>/downloads`. */
    fun getDownloadsDirectory(): String {
        downloadsDirectory?.let { return it }
        val custom = customFileRootPath
        if (custom != null && isDirectoryWritable(custom)) {
            downloadsDirectory = custom
            return custom
        }
        val directory = ensureDirectoryExists(LocalPath.join(baseAppDirectoryPath(), DOWNLOADS))
        excludeFromBackup(directory)
        downloadsDirectory = directory
        return directory
    }

    /** The artwork directory, created and then kept until [refreshCustomPath]: `artwork` beside a custom folder when writable, else `<base>/artwork`. */
    fun getArtworkDirectory(): String {
        artworkDirectoryPath?.let { return it }
        val custom = customFileRootPath
        if (custom != null) {
            val beside = LocalPath.join(LocalPath.dirname(custom), ARTWORK)
            if (isDirectoryWritable(beside)) {
                artworkDirectoryPath = beside
                return beside
            }
        }
        val directory = ensureDirectoryExists(LocalPath.join(baseAppDirectoryPath(), ARTWORK))
        excludeFromBackup(directory)
        artworkDirectoryPath = directory
        return directory
    }

    /** Marks an app-owned root excluded from device backup; a refusal is logged, never fatal. */
    private fun excludeFromBackup(directory: String) {
        val exclude = platform.excludeFromBackup ?: return
        try {
            exclude(directory)
        } catch (e: Exception) {
            Log.w(TAG, e) { "Failed to exclude $directory from backup" }
        }
    }

    /** The artwork file of [thumbPath] (an artwork storage key) on [serverId]: `<artwork>/<md5 of "serverId:key">.jpg`. */
    fun getArtworkPathFromThumb(serverId: ServerId, thumbPath: String): String =
        LocalPath.join(getArtworkDirectory(), "${md5Hex("$serverId:$thumbPath")}.jpg")

    /**
     * Every file the image [pathOrUrl] (a raw artwork path or URL, or its storage key) of [serverId] can be saved as,
     * the one it is saved as now first. A Jellyfin or Emby image's key holds the address the server was reached at, so
     * the image can have been saved under another of the server's addresses.
     */
    fun artworkFiles(serverId: ServerId, pathOrUrl: String): Sequence<String> = sequence {
        val key = artworkStorageKey(pathOrUrl)
        yield(getArtworkPathFromThumb(serverId, key))
        // As a key spells them (host in lower case, no default port).
        val addresses = serverAddresses(serverId).map { artworkStorageKey("$it$KEY_PROBE").removeSuffix(KEY_PROBE) }
        val address = addresses.filter { key.startsWith("$it/") }.maxByOrNull { it.length } ?: return@sequence
        for (other in addresses.distinct()) {
            if (other != address) yield(getArtworkPathFromThumb(serverId, other + key.removePrefix(address)))
        }
    }

    /**
     * The scrub previews saved with [ratingKey]'s download on [serverId], whatever the download location:
     * `<artwork>/previews/<md5 of "serverId:ratingKey">`, one `part<N>` folder per file. Not created here.
     */
    fun getScrubPreviewsDirectory(serverId: ServerId, ratingKey: String): String =
        LocalPath.join(getArtworkDirectory(), PREVIEWS, md5Hex("$serverId:$ratingKey"))

    /**
     * File [partIndex]'s (0-based) folder in [getScrubPreviewsDirectory]: [SCRUB_PREVIEW_BIF], or the trickplay sheets
     * `<sheet>.jpg` with their layout in [SCRUB_PREVIEW_SHEETS] (written last). Not created here.
     */
    fun getScrubPreviewDirectory(serverId: ServerId, ratingKey: String, partIndex: Int): String =
        LocalPath.join(getScrubPreviewsDirectory(serverId, ratingKey), "part${partIndex + 1}")

    /** `<downloads>/<serverId>/<itemId>`, created; both ids as [sanitizeFileName] makes them. */
    fun getMediaDirectory(serverId: ServerId, ratingKey: String): String = downloadsSubdirectory(itemComponents(serverId.value, ratingKey))

    fun getVideoFilePath(serverId: ServerId, ratingKey: String, extension: String): String =
        LocalPath.join(getMediaDirectory(serverId, ratingKey), "video.$extension")

    /** `<base>/downloads`, whatever folder downloads go to now: a document's sidecars live there. */
    val appDownloadsDirectory: String get() = LocalPath.join(baseAppDirectoryPath(), DOWNLOADS)

    /**
     * The subtitles of an item's storage-access-framework documents: `<serverId>/<itemId>/subtitles` in
     * [appDownloadsDirectory], a later file's ([partIndex] above 0, of a stacked item) in `part<N>` below it, so one
     * file's sidecars are never offered while another plays. Not created here.
     */
    fun documentSubtitlesDirectory(serverId: ServerId, ratingKey: String, partIndex: Int = 0): String {
        val item = LocalPath.join(appDownloadsDirectory, *itemComponents(serverId.value, ratingKey).toTypedArray(), "subtitles")
        return if (partIndex == 0) item else LocalPath.join(item, "part${partIndex + 1}")
    }

    /**
     * The path in [appDownloadsDirectory] that earlier releases named a movie's or episode's document sidecars after
     * (`<path>_subs`, an episode's `<path>.jpg`); null for other kinds.
     */
    fun earlierDocumentSidecarBase(item: MediaItem, showYear: Int? = null): String? {
        if (item.title == null) return null
        return when {
            item.isEpisode -> LocalPath.join(appDownloadsDirectory, *getEpisodeSafPathComponents(item, showYear).toTypedArray(), getEpisodeSafBaseName(item))
            item.isMovie -> LocalPath.join(appDownloadsDirectory, *getMovieSafPathComponents(item).toTypedArray(), getMovieSafBaseName(item))
            else -> null
        }
    }

    /** The `subtitles` folder beside [videoPath] in the item's own `<serverId>/<itemId>` folder; null in any other folder. */
    fun itemFolderSubtitlesDirectory(serverId: ServerId, ratingKey: String, videoPath: String): String? {
        val folder = LocalPath.dirname(videoPath)
        val names = listOf(LocalPath.basename(LocalPath.dirname(folder)), LocalPath.basename(folder))
        return if (names == itemComponents(serverId.value, ratingKey)) LocalPath.join(folder, "subtitles") else null
    }

    /**
     * The path (or bare name) of file [partIndex] (0-based, above 0) of an item stacked across several files, beside
     * [firstFilePath]: `<first file without extension> - part<N>.<extension>`.
     */
    fun partFilePath(firstFilePath: String, partIndex: Int, extension: String): String {
        require(partIndex > 0) { "Part 0 is the first file itself" }
        return "${LocalPath.withoutExtension(firstFilePath)} - part${partIndex + 1}.$extension"
    }

    fun getMovieDirectory(movie: MediaItem): String = downloadsSubdirectory(getMovieSafPathComponents(movie))

    fun getMovieVideoPath(movie: MediaItem, extension: String): String =
        LocalPath.join(getMovieDirectory(movie), getMovieSafFileName(movie, extension))

    /**
     * The season directory of an episode ([MediaItem.parentIndex] is its season); [showYear] is the show's premiere
     * year (an episode's year can differ).
     */
    fun getSeasonDirectory(metadata: MediaItem, showYear: Int? = null): String =
        downloadsSubdirectory(getEpisodeSafPathComponents(metadata, showYear))

    fun getEpisodeVideoPath(episode: MediaItem, extension: String, showYear: Int? = null): String =
        LocalPath.join(getSeasonDirectory(episode, showYear), "${formatEpisodeFileName(episode)}.$extension")

    /** A downloaded video's sidecar subtitle directory: its path with the extension replaced by `_subs`. */
    fun sidecarSubtitlesDirectoryPath(videoPath: String): String = videoPath.replace(EXTENSION, "_subs")

    fun getTrackAlbumDirectory(track: MediaItem): String = downloadsSubdirectory(getTrackSafPathComponents(track))

    fun getTrackAudioPath(track: MediaItem, extension: String): String =
        LocalPath.join(getTrackAlbumDirectory(track), getTrackSafFileName(track, extension))

    /**
     * [absolutePath] relative to the base directory when inside it (so it survives the app's container moving), else
     * unchanged (a custom folder, which doesn't move with the app). Containment is by components: a sibling
     * `<base>-external` is not inside.
     */
    fun toRelativePath(absolutePath: String): String {
        val base = baseAppDirectoryPath()
        return if (LocalPath.isWithin(base, absolutePath)) LocalPath.relative(absolutePath, base) else absolutePath
    }

    /**
     * The [DownloadTask] base directory and directory for a target file: relative to [baseDirectory] inside the app's
     * storage, so a task persisted across a restart follows the app's container; [BaseDirectory.ROOT] with the
     * absolute directory for a custom folder.
     */
    fun resolveTaskDirectory(absolutePath: String): TaskDirectory {
        val relative = toRelativePath(absolutePath)
        if (relative == absolutePath) return TaskDirectory(BaseDirectory.ROOT, LocalPath.dirname(absolutePath))
        return TaskDirectory(platform.baseDirectory, LocalPath.dirname(relative))
    }

    /** [relativePath] under the base directory; an absolute path is returned unchanged. */
    fun toAbsolutePath(relativePath: String): String =
        if (LocalPath.isAbsolute(relativePath)) relativePath else LocalPath.join(baseAppDirectoryPath(), relativePath)

    /**
     * The absolute file of a stored path. Candidates, in order: the path as stored (joined to the base when relative);
     * for an absolute path holding the base twice, the part after the second copy; for a relative path holding the
     * base, the part after it; the tail from the last `downloads/`. The first that exists wins, else the first.
     */
    fun ensureAbsolutePath(storedPath: String): String {
        val base = baseAppDirectoryPath()
        val candidates = LinkedHashSet<String>()
        fun add(candidate: String) {
            if (candidate.isNotEmpty()) candidates += LocalPath.normalize(candidate)
        }
        fun tailAfter(index: Int) = storedPath.substring(index + base.length).trimStart('/', '\\')
        if (LocalPath.isAbsolute(storedPath)) {
            add(storedPath)
            val first = storedPath.indexOf(base)
            if (first != -1) {
                val second = storedPath.indexOf(base, first + base.length)
                if (second != -1) add(LocalPath.join(base, tailAfter(second)))
            }
            val downloads = storedPath.lastIndexOf("$DOWNLOADS/")
            if (downloads != -1) add(toAbsolutePath(storedPath.substring(downloads)))
        } else {
            add(toAbsolutePath(storedPath))
            val nested = storedPath.indexOf(base)
            if (nested > 0) add(LocalPath.join(base, tailAfter(nested)))
            val downloads = storedPath.lastIndexOf("$DOWNLOADS/")
            if (downloads >= 0) add(toAbsolutePath(storedPath.substring(downloads)))
        }
        return candidates.firstOrNull { fileSystem.exists(Path(it)) } ?: candidates.firstOrNull() ?: toAbsolutePath(storedPath)
    }

    /**
     * The file a download wrote as [storedPath], to delete: unlike [ensureAbsolutePath], never a same-named file in the
     * app's storage while the folder it was written to is away. Only a path inside the app's storage, or inside its
     * container before that moved ([isMovedContainer]), follows it.
     */
    fun writtenPath(storedPath: String): String {
        val resolved = ensureAbsolutePath(storedPath)
        if (!LocalPath.isAbsolute(storedPath)) return resolved
        val base = baseAppDirectoryPath()
        val root = storedPath.substringBeforeLast("/$DOWNLOADS/")
        return if (LocalPath.isWithin(base, storedPath) || isMovedContainer(root, base)) resolved else LocalPath.normalize(storedPath)
    }

    /** Whether [earlier] and [now] are one directory of an iOS container that moved: the same but for its UUID. */
    private fun isMovedContainer(earlier: String, now: String): Boolean {
        val before = earlier.split('/')
        val after = now.split('/')
        if (before.size != after.size) return false
        val changed = before.indices.filter { before[it] != after[it] }
        return changed.size == 1 && CONTAINER_ID.matches(before[changed[0]]) && CONTAINER_ID.matches(after[changed[0]])
    }

    /** `["Movies", "<Title> (<Year>)"]`. */
    fun getMovieSafPathComponents(movie: MediaItem): List<String> = listOf("Movies", movieFolderName(movie))

    /** `["TV Shows", "<Show> (<Year>)", "Season <NN>"]`, the season from [MediaItem.parentIndex]. */
    fun getEpisodeSafPathComponents(episode: MediaItem, showYear: Int? = null): List<String> =
        listOf("TV Shows", showFolderName(episode, showYear), "Season ${pad(episode.parentIndex ?: 0)}")

    fun getShowSafPathComponents(metadata: MediaItem, showYear: Int? = null): List<String> =
        listOf("TV Shows", showFolderName(metadata, showYear))

    /** `["Music", "<Album artist>", "<Album>"]`, `Unknown Artist`/`Unknown Album` when missing or emptied. */
    fun getTrackSafPathComponents(track: MediaItem): List<String> {
        val artist = sanitizeFileName(track.albumArtistTitle.orEmpty()).ifEmpty { "Unknown Artist" }
        val album = sanitizeFileName(track.albumTitle.orEmpty()).ifEmpty { "Unknown Album" }
        return listOf("Music", artist, album)
    }

    fun getMovieSafFileName(movie: MediaItem, extension: String): String = "${movieFileBaseName(movie)}.$extension"

    fun getMovieSafBaseName(movie: MediaItem): String = movieFileBaseName(movie)

    fun getEpisodeSafFileName(episode: MediaItem, extension: String): String = "${formatEpisodeFileName(episode)}.$extension"

    fun getEpisodeSafBaseName(episode: MediaItem): String = formatEpisodeFileName(episode)

    fun getTrackSafFileName(track: MediaItem, extension: String): String = "${formatTrackFileName(track)}.$extension"

    /**
     * The directory components and file name of a download's target, shared by the enqueue that writes it and the
     * completion that looks it up. [serverId] is read only for kinds without their own layout.
     */
    fun safTarget(metadata: MediaItem, extension: String, showYear: Int? = null, serverId: String?): SafTarget = when {
        metadata.isMovie -> SafTarget(getMovieSafPathComponents(metadata), getMovieSafFileName(metadata, extension))
        metadata.isEpisode -> SafTarget(getEpisodeSafPathComponents(metadata, showYear), getEpisodeSafFileName(metadata, extension))
        metadata.isTrack -> SafTarget(getTrackSafPathComponents(metadata), getTrackSafFileName(metadata, extension))
        else -> SafTarget(itemComponents(requireNotNull(serverId) { "A ${metadata.kind} target needs its server id" }, metadata.id), "video.$extension")
    }

    fun isSafUri(storedPath: String): Boolean = storedPath.startsWith("content://")

    /** A `content://` URI as stored, else [ensureAbsolutePath]. */
    fun getReadablePath(storedPath: String): String = if (isSafUri(storedPath)) storedPath else ensureAbsolutePath(storedPath)

    /**
     * The download's identity in its file names, `[<first 8 hex of md5("serverId:itemId")>]`: titles alone collide
     * (one movie in two libraries, or on a Plex and a Jellyfin server). It must never change: in-flight downloads and
     * storage-access-framework recovery look files up by it.
     */
    private fun itemTag(item: MediaItem): String = "[${md5Hex(item.globalKey).substring(0, 8)}]"

    private fun formatEpisodeFileName(episode: MediaItem): String {
        val title = sanitizeFileName(requireNotNull(episode.title) { "An episode without a title has no file name" })
        return "S${pad(episode.parentIndex ?: 0)}E${pad(episode.index ?: 0)} - $title ${itemTag(episode)}"
    }

    private fun formatTitleWithYear(title: String, year: Int?): String {
        val sanitized = sanitizeFileName(title)
        return if (year != null) "$sanitized ($year)" else sanitized
    }

    private fun movieFolderName(movie: MediaItem): String =
        formatTitleWithYear(requireNotNull(movie.title) { "A movie without a title has no folder" }, movie.year)

    /** The folder stays title-only, so copies of one title share it; the file is the item's. */
    private fun movieFileBaseName(movie: MediaItem): String = "${movieFolderName(movie)} ${itemTag(movie)}"

    private fun showFolderName(metadata: MediaItem, showYear: Int?): String {
        val title = metadata.grandparentTitle ?: requireNotNull(metadata.title) { "A show without a title has no folder" }
        return formatTitleWithYear(title, showYear ?: metadata.year)
    }

    private fun formatTrackFileName(track: MediaItem): String {
        val title = "${sanitizeFileName(requireNotNull(track.title) { "A track without a title has no file name" })} ${itemTag(track)}"
        val number = track.trackNumber ?: return title
        val disc = track.discNumber
        return if (disc != null && disc > 1) "$disc-${pad(number)} - $title" else "${pad(number)} - $title"
    }

    /** The folders of an item with no title layout: its server's and its own id, which the server chooses. */
    private fun itemComponents(serverId: String, itemId: String): List<String> =
        listOf(sanitizeFileName(serverId).ifEmpty { "_" }, sanitizeFileName(itemId).ifEmpty { "_" })

    /** The folder at [components] under the downloads root, created; refused when it would land outside the root. */
    private fun downloadsSubdirectory(components: List<String>): String {
        val root = getDownloadsDirectory()
        val directory = LocalPath.join(root, *components.toTypedArray())
        check(LocalPath.isWithin(root, directory)) { "Download folder $directory is outside the downloads root" }
        return ensureDirectoryExists(directory)
    }

    private fun ensureDirectoryExists(directory: String): String {
        try {
            fileSystem.createDirectories(Path(directory))
        } catch (e: IOException) {
            throw DownloadStorageException("Cannot create directory", directory, e)
        }
        return directory
    }

    companion object {
        private const val TAG = "DownloadStorage"
        internal const val DOWNLOADS = "downloads"
        internal const val ARTWORK = "artwork"
        private const val KEY_PROBE = "/?a=1"
        const val PATH_TYPE_FILE = "file"
        const val PATH_TYPE_SAF = "saf"
        const val SCRUB_PREVIEW_BIF = "index.bif"
        const val SCRUB_PREVIEW_SHEETS = "trickplay.json"
        private const val PREVIEWS = "previews"
        private val EXTENSION = Regex("""\.[^.]+$""")
        private val ILLEGAL = Regex("""[<>:"/\\|?*\u0000-\u001F\u007F]""")
        private val CONTAINER_ID = Regex("[0-9A-Fa-f]{8}(-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}")
        private val EDGE_DOTS = Regex("""^\.+|\.+$""")

        /** The most UTF-8 bytes a name part takes, leaving room in a 255-byte file name for its prefix, tag and suffix. */
        internal const val MAX_NAME_BYTES = 120

        /** Names Windows reserves for devices, with or without an extension. */
        private val RESERVED = setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }

        /**
         * One safe path component from server text (a title, a server or item id): drops `<>:"/\|?*` and control
         * characters, then leading and trailing dots; other dots become `_`; trimmed; cut to [MAX_NAME_BYTES] UTF-8
         * bytes on a character boundary; a Windows device name gets a leading `_`. Can be empty.
         */
        internal fun sanitizeFileName(name: String): String {
            val cleaned = name.replace(ILLEGAL, "").replace(EDGE_DOTS, "").replace('.', '_').trim()
            val short = takeUtf8Bytes(cleaned, MAX_NAME_BYTES).trim()
            return if (short.uppercase() in RESERVED) "_$short" else short
        }

        /** The longest prefix of [text] within [maxBytes] UTF-8 bytes that doesn't split a character. */
        private fun takeUtf8Bytes(text: String, maxBytes: Int): String {
            var bytes = 0
            var end = 0
            while (end < text.length) {
                val c = text[end]
                val pair = c.isHighSurrogate() && end + 1 < text.length && text[end + 1].isLowSurrogate()
                val size = when {
                    pair -> 4
                    c.code < 0x80 -> 1
                    c.code < 0x800 -> 2
                    else -> 3
                }
                if (bytes + size > maxBytes) break
                bytes += size
                end += if (pair) 2 else 1
            }
            return text.substring(0, end)
        }

        private fun pad(number: Int): String = number.toString().padStart(2, '0')

        @OptIn(DelicateCryptographyApi::class)
        internal fun md5Hex(text: String): String =
            cryptoProvider.get(MD5).hasher().hashBlocking(text.encodeToByteArray()).toHexString()
    }
}
