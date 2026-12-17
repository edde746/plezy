package com.edde746.plezy.presentation.books

import com.edde746.plezy.books.BookBlock
import com.edde746.plezy.books.BookDocument
import com.edde746.plezy.books.BookDownloadDenied
import com.edde746.plezy.books.isBookImage
import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.jellyfin.JellyfinClient
import com.edde746.plezy.model.BookFormat
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.bookFormat
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.servers.WatchStateNotifier
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.settings.AppSetting
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.strings.T
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class BookReaderState(
    val title: String = "",
    val format: BookFormat? = null,
    val count: Int = 0,
    val page: Int = 0,
    val loading: Float = 0f,
    val error: String? = null,
    val saveFailed: Boolean = false,
    val pdfPath: String? = null,
    val rightToLeft: Boolean = false,
    val spread: Boolean = false,
    val textSize: Int = 18,
    val serif: Boolean = true,
) {
    val step get() = if (spread && format != BookFormat.EPUB) 2 else 1
    private val first get() = page / step * step
    val position: String get() = when {
        count == 0 -> T.books.loading
        format == BookFormat.EPUB -> T.books.section((page + 1).toString(), count.toString())
        step == 2 && first + 1 < count -> T.books.spreadPages((first + 1).toString(), (first + 2).toString(), count.toString())
        else -> T.books.page((page + 1).toString(), count.toString())
    }
}

/** Only settled, changed pages are saved. The session owns writes so leaving a reader can flush its last turn. */
internal class ReadingProgress(
    private val session: CoroutineScope,
    private val lock: Mutex,
    private val save: suspend (Long) -> Unit,
    private val failed: (Boolean) -> Unit,
) {
    private var revision = 0L
    private var pending: Long? = null
    private var timer: Job? = null

    fun movedTo(offset: Long) {
        revision++
        pending = offset
        timer?.cancel()
        timer = session.launch {
            delay(750)
            flush()
        }
    }

    fun flush() {
        timer?.cancel()
        val offset = pending ?: return
        val saving = revision
        pending = null
        session.launch {
            lock.withLock {
                try {
                    save(offset)
                    failed(false)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A more recent turn may already be queued behind this write with pending cleared.
                    if (saving == revision) {
                        pending = offset
                        failed(true)
                    }
                }
            }
        }
    }
}

/** Retained for one reader route. Page rendering belongs to the platform. Archive and account state stay here. */
class BookReaderStore internal constructor(
    private val route: Route.BookReader,
    private val client: JellyfinClient?,
    private val current: (MediaItem) -> MediaItem,
    private val settings: DeviceSettingsRepository,
    private val session: CoroutineScope,
    watch: WatchStateNotifier,
    saveLock: Mutex,
) {
    private val scope = session.childScope()
    private val mutable = MutableStateFlow(BookReaderState())
    val state = mutable.asStateFlow()
    private var item: MediaItem? = null
    private var document: BookDocument? = null
    private var opening: Job? = null
    private val reads = Semaphore(3)
    private val progress = ReadingProgress(session, saveLock, { offset ->
        val book = checkNotNull(item)
        val server = checkNotNull(client)
        server.writePlayState(book, offset.milliseconds, book.isWatched, Clock.System.now())
        watch.notifyProgress(book, offset, book.isWatched, server.cacheServerId, serverAcknowledged = true)
    }, { failed -> mutable.update { it.copy(saveFailed = failed) } })

    init {
        retry()
    }

    fun retry() {
        if (opening?.isActive == true || state.value.count > 0) return
        mutable.value = BookReaderState()
        opening = scope.launch {
            document?.close()
            document = null
            try {
                val server = checkNotNull(client)
                val book = current(checkNotNull(server.fetchItem(route.itemId)))
                item = book
                val format = book.bookFormat
                mutable.value = BookReaderState(
                    title = book.title.orEmpty(), format = format,
                    rightToLeft = format == BookFormat.CBZ && settings.value(AppSettings.bookRightToLeft),
                    spread = format != BookFormat.EPUB && settings.value(AppSettings.bookSpread),
                    textSize = settings.value(AppSettings.bookTextSize), serif = settings.value(AppSettings.bookSerif),
                )
                if (format == null) {
                    mutable.update { it.copy(error = T.books.unsupported) }
                    return@launch
                }
                val doc = BookDocument(server.bookBytes(book.id))
                document = doc
                doc.open(format) { amount ->
                    mutable.update { if (amount - it.loading >= .01f) it.copy(loading = amount) else it }
                }
                if (format == BookFormat.PDF) mutable.update { it.copy(pdfPath = doc.localPath) } else ready(doc.pages.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                document?.close()
                mutable.update { it.copy(error = if (e is BookDownloadDenied) T.books.denied else T.books.openError) }
            }
        }
    }

    /** The native PDF engine supplies the actual count. A failed open reports zero. */
    fun pdfOpened(count: Int) {
        if (state.value.format != BookFormat.PDF || state.value.count != 0) return
        if (count in 1..100000) ready(count) else mutable.update { it.copy(error = T.books.openError, pdfPath = null) }
    }

    private fun ready(count: Int) {
        val offset = if (route.fromStart) 0L else item?.viewOffsetMs ?: 0L
        mutable.update { it.copy(count = count, page = checkNotNull(it.format).page(offset, count)) }
    }

    fun settled(page: Int) {
        val old = state.value
        if (page == old.page || page !in 0 until old.count) return
        mutable.value = old.copy(page = page)
        progress.movedTo(checkNotNull(old.format).offset(page, old.count))
    }

    fun flush() = progress.flush()

    fun pageName(index: Int): String = document?.pages?.getOrNull(index)?.substringAfterLast('/')?.substringBeforeLast('.').orEmpty()

    suspend fun chapter(index: Int): List<BookBlock>? = load { it.epub?.chapter(index) }

    suspend fun image(index: Int): ByteArray? = load { doc ->
        val path = doc.pages[index]
        require(path.isBookImage())
        doc.archive?.bytes(path)
    }

    suspend fun illustration(path: String): ByteArray? = load {
        require(path.isBookImage())
        it.archive?.bytes(path)
    }

    private suspend fun <T> load(read: suspend (BookDocument) -> T?): T? = try {
        withContext(Dispatchers.Default) { reads.withPermit { read(checkNotNull(document)) } }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    fun toggleDirection() {
        if (state.value.format == BookFormat.CBZ) change(AppSettings.bookRightToLeft, !state.value.rightToLeft) { copy(rightToLeft = it) }
    }

    fun toggleSpread() {
        if (state.value.format != BookFormat.EPUB) change(AppSettings.bookSpread, !state.value.spread) { copy(spread = it) }
    }

    fun toggleSerif() = change(AppSettings.bookSerif, !state.value.serif) { copy(serif = it) }
    fun resize(size: Int) = change(AppSettings.bookTextSize, size.coerceIn(12, 36)) { copy(textSize = it) }

    private fun <T> change(setting: AppSetting<T>, value: T, apply: BookReaderState.(T) -> BookReaderState) {
        mutable.update { it.apply(value) }
        session.launch { settings.set(setting, value) }
    }

    fun close() {
        flush()
        scope.coroutineContext.job.invokeOnCompletion { document?.close() }
        scope.cancel()
    }
}
