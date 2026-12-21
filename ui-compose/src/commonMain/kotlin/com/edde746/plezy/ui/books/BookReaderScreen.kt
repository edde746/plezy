package com.edde746.plezy.ui.books

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.LocalPlatformContext
import com.edde746.plezy.books.BookBlock
import com.edde746.plezy.model.BookFormat
import com.edde746.plezy.presentation.books.BookReaderState
import com.edde746.plezy.presentation.books.BookReaderStore
import com.edde746.plezy.presentation.browse.PlaceholderKind
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.app.LocalPlezyPlatform
import com.edde746.plezy.ui.components.*
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.image.LocalArtworkDisplay
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.settings.PlezySlider
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Both toolbars overlap the full-screen page, so geometric D-pad search cannot reach them. */
internal class ReaderFocus {
    val page = FocusRequester()
    private val picker = FocusRequester()
    private val slider = FocusRequester()

    fun pager(controls: Boolean, multiplePages: Boolean) = Modifier.focusRequester(page).focusProperties {
        if (controls) {
            up = picker
            if (multiplePages) down = slider
        }
    }

    val header = Modifier.focusProperties { down = page }
    val pages = Modifier.focusRequester(picker)
    val footer = Modifier.focusProperties { up = page }
    val progress = Modifier.focusRequester(slider)
}

@Composable
internal fun BookReaderScreen(store: BookReaderStore, onBack: () -> Unit) {
    val state by store.state.collectAsState()
    val context = LocalPlatformContext.current
    val pages = remember(store, context) { BookPages(store, context) }
    DisposableEffect(pages) { onDispose { store.flush(); pages.close() } }
    LaunchedEffect(pages, state.pdfPath) { state.pdfPath?.let { pages.open(it) } }
    var controls by remember(store) { mutableStateOf(true) }
    var options by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    val text = state.format == BookFormat.EPUB
    val focus = remember { ReaderFocus() }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(PlezyColors.Background).layoutProbe("bookReader", reportsFocus = false)) {
        val error = state.error
        if (state.count == 0) {
            Column(Modifier.fillMaxSize()) {
                ScreenHeader(state.title.ifBlank { T.books.loading }, onBack = onBack)
                when {
                    error != null -> ErrorState(error, onRetry = if (error == T.books.unsupported) null else store::retry)
                    state.loading > 0f -> LinearProgressIndicator({ state.loading }, Modifier.fillMaxWidth(), color = PlezyColors.Primary)
                    else -> LoadingState()
                }
            }
            return@Box
        }
        // Recreate the pager at the same physical page when switching layouts. A cancelled drag never publishes.
        key(store, state.step, state.rightToLeft) {
            val step = state.step
            val start = remember { state.page / step }
            val pager = rememberPagerState(start) { (state.count + step - 1) / step }
            val jump: (Int) -> Unit = { index ->
                if (index in 0 until pager.pageCount) scope.launch {
                    if (kotlin.math.abs(pager.currentPage - index) > 1) pager.scrollToPage(index)
                    else pager.animateScrollToPage(index)
                }
            }
            val delta = if (state.rightToLeft) -1 else 1
            LaunchedEffect(pager) {
                focus.page.requestFocus()
                snapshotFlow { pager.settledPage }.collect { index ->
                    if (store.state.value.page / step != index) store.settled(index * step)
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val pixels = with(LocalDensity.current) { (maxOf(maxWidth / step, maxHeight).toPx() * 1.25f).roundToInt().coerceIn(1024, 2304) }
                HorizontalPager(
                    state = pager,
                    reverseLayout = state.rightToLeft,
                    beyondViewportPageCount = if (text || step == 2) 0 else 1,
                    modifier = Modifier.fillMaxSize().then(focus.pager(controls, pager.pageCount > 1)).onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) false
                        else when (event.key) {
                            Key.DirectionLeft -> { jump(pager.currentPage - delta); true }
                            Key.DirectionRight -> { jump(pager.currentPage + delta); true }
                            Key.PageDown -> { jump(pager.currentPage + 1); true }
                            Key.PageUp -> { jump(pager.currentPage - 1); true }
                            Key.MoveHome -> { jump(0); true }
                            Key.MoveEnd -> { jump(pager.pageCount - 1); true }
                            Key.Enter, Key.DirectionCenter, Key.Spacebar -> { controls = !controls; true }
                            else -> false
                        }
                    }.focusable(),
                ) { index ->
                    if (text) {
                        Chapter(store, pages, state, index, pixels) { controls = !controls }
                    } else {
                        ZoomPage(onTap = { fraction ->
                            when {
                                fraction < .22f -> jump(index - delta)
                                fraction > .78f -> jump(index + delta)
                                else -> controls = !controls
                            }
                        }) {
                            Row(Modifier.fillMaxSize()) {
                                repeat(step) { slot ->
                                    val page = index * step + if (state.rightToLeft) step - 1 - slot else slot
                                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                        if (page < state.count) PageImage(pages, page, pixels, Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(controls, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
                ScreenHeader(
                    state.title, focus.header.background(PlezyColors.Background.copy(alpha = .94f)),
                    subtitle = state.position, onBack = onBack,
                ) {
                    HeaderAction(if (text) PlezyIcons.ListAll else PlezyIcons.Apps, if (text) T.books.contents else T.books.browsePages,
                        { picker = true }, "bookReader.pages", focus.pages)
                    HeaderAction(PlezyIcons.Tune, T.common.settings, { options = true }, "bookReader.options")
                }
            }
            AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                Column(Modifier.fillMaxWidth().background(PlezyColors.Background.copy(alpha = .94f)).padding(12.dp)) {
                    if (state.saveFailed) InlineError(T.books.saveError)
                    var dragging by remember { mutableStateOf<Float?>(null) }
                    Row(focus.footer, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        fun turn(by: Int) = jump(pager.currentPage + by)
                        PlezyIconButton(PlezyIcons.ChevronLeft, if (delta > 0) T.books.previous else T.books.next,
                            { turn(-delta) }, enabled = pager.currentPage - delta in 0 until pager.pageCount)
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            if (pager.pageCount > 1) {
                                CompositionLocalProvider(LocalLayoutDirection provides if (state.rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                                    PlezySlider(dragging ?: pager.settledPage.toFloat(), { dragging = it }, 0f..(pager.pageCount - 1).toFloat(),
                                        0, T.books.progress, focus.progress, onChangeFinished = {
                                            dragging?.let { jump(it.roundToInt()) }
                                            dragging = null
                                        })
                                }
                            } else Text(state.position)
                        }
                        PlezyIconButton(PlezyIcons.ChevronRight, if (delta > 0) T.books.next else T.books.previous,
                            { turn(delta) }, enabled = pager.currentPage + delta in 0 until pager.pageCount)
                    }
                }
            }
            if (picker) PagePicker(store, pages, state, { picker = false }) {
                picker = false
                jump(it / step)
            }
        }
        if (options) ReaderOptions(store, state) { options = false }
    }
}

@Composable
private fun ReaderOptions(store: BookReaderStore, state: BookReaderState, dismiss: () -> Unit) {
    PlezySheet(dismiss, title = T.common.settings, probe = "bookReader.optionsSheet") {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.format == BookFormat.EPUB) {
                Text("${T.books.textSize} · ${state.textSize}", style = MaterialTheme.typography.titleMedium)
                PlezySlider(state.textSize.toFloat(), { store.resize(it.roundToInt()) }, 12f..36f, 23, T.books.textSize)
                PlezyChip(T.books.serif, state.serif, store::toggleSerif, checkmark = true)
            } else {
                PlezyChip(T.books.spread, state.spread, store::toggleSpread, leadingIcon = PlezyIcons.MenuBook, checkmark = true)
                if (state.format == BookFormat.CBZ) {
                    PlezyChip(T.books.rtl, state.rightToLeft, store::toggleDirection, leadingIcon = PlezyIcons.SwapHoriz, checkmark = true)
                }
            }
        }
    }
}

@Composable
private fun PagePicker(
    store: BookReaderStore, pages: BookPages, state: BookReaderState, dismiss: () -> Unit, select: (Int) -> Unit,
) {
    val text = state.format == BookFormat.EPUB
    PlezySheet(dismiss, title = if (text) T.books.contents else T.books.browsePages, probe = "bookReader.picker") {
        val grid = rememberLazyGridState(state.page)
        LazyVerticalGrid(
            if (text) GridCells.Fixed(1) else GridCells.Adaptive(108.dp), Modifier.fillMaxWidth().heightIn(max = 540.dp),
            state = grid, contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(state.count) { index ->
                val selected = index == state.page
                PlezySurface({ select(index) }, selected = selected, color = if (selected) PlezyColors.Primary else PlezyColors.SurfaceHigh,
                    contentColor = if (selected) PlezyColors.OnPrimary else PlezyColors.Text) {
                    if (text) Text("${index + 1}   ${store.pageName(index)}", Modifier.padding(14.dp))
                    else Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        PageImage(pages, index, PREVIEW_PIXELS, Modifier.fillMaxWidth().aspectRatio(.70f))
                        Text((index + 1).toString(), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomPage(onTap: (Float) -> Unit, content: @Composable () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val tap by rememberUpdatedState(onTap)
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val center = Offset(constraints.maxWidth / 2f, constraints.maxHeight / 2f)
        fun clamp(value: Offset): Offset {
            val bounds = center * (zoom - 1)
            return Offset(value.x.coerceIn(-bounds.x, bounds.x), value.y.coerceIn(-bounds.y, bounds.y))
        }
        val gestures = rememberTransformableState { centroid, scale, pan, _ ->
            val anchor = if (centroid.isSpecified) centroid - center else Offset.Zero
            val previous = zoom
            zoom = (zoom * scale).coerceIn(1f, 5f)
            offset = clamp(anchor + (offset - anchor) * (zoom / previous) + pan)
        }
        Box(Modifier.fillMaxSize().transformable(gestures, canPan = { zoom > 1f })
            .pointerInput(center) {
                detectTapGestures(
                    onTap = { tap(if (zoom > 1f) .5f else it.x / size.width) },
                    onDoubleTap = {
                        zoom = if (zoom > 1f) 1f else 2.5f
                        offset = clamp((center - it) * (zoom - 1))
                    },
                )
            }.graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = offset.x
                translationY = offset.y
            }) { content() }
    }
}

@Composable
private fun PageImage(pages: BookPages, index: Int, pixels: Int, modifier: Modifier, image: String? = null) {
    // A reused cell must never show another page, even for one frame.
    key(pages, index, image, pixels) {
        val cached = remember { if (image == null) pages.cache.get(index, pixels) else null }
        val preview = remember { if (image == null && cached == null) pages.cache.preview(index) else null }
        ReaderImage(
            modifier, cached, preview, thumbnail = pixels == PREVIEW_PIXELS,
            animate = !LocalArtworkDisplay.current.reduced && !LocalPlezyPlatform.current.reducedMotion,
        ) { pages.load(index, pixels, image) }
    }
}

/** Memory hits draw in the first frame. Only a genuinely new image fades in, without relaying out its tile. */
@Composable
internal fun ReaderImage(
    modifier: Modifier,
    cached: ImageBitmap?,
    preview: ImageBitmap?,
    thumbnail: Boolean,
    animate: Boolean,
    load: suspend () -> ImageBitmap?,
) {
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var bitmap by remember { mutableStateOf(cached) }
    if (cached == null) {
        LaunchedEffect(retry) {
            failed = false
            bitmap = load()
            failed = bitmap == null
        }
    }
    val ready = bitmap
    val alpha = if (animate && cached == null && preview == null) {
        animateFloatAsState(if (ready == null) 0f else 1f, tween(150), label = "bookImage")
    } else null
    if (ready != null) {
        val fade = if (alpha == null) Modifier else Modifier.graphicsLayer {
            this.alpha = alpha.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
        Image(ready, T.books.illustration, modifier.then(fade), contentScale = ContentScale.Fit)
    } else if (preview != null && !failed) {
        Image(preview, T.books.illustration, modifier, contentScale = ContentScale.Fit)
    } else if (thumbnail && !failed) {
        ArtworkPlaceholder(PlaceholderKind.BOOK, modifier)
    } else Box(modifier, contentAlignment = Alignment.Center) {
        if (failed) PlezyIconButton(PlezyIcons.Refresh, T.nav.retry, { retry++ })
        else {
            // Avoid flashing a spinner on quick page turns.
            val waited by produceState(false) { delay(180); value = true }
            if (waited) LoadingState()
        }
    }
}

@Composable
private fun Chapter(store: BookReaderStore, pages: BookPages, state: BookReaderState, index: Int, pixels: Int, toggle: () -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val blocks by produceState<List<BookBlock>?>(null, store, index, retry) {
        failed = false
        value = store.chapter(index)
        failed = value == null
    }
    val chapter = blocks
    val tap by rememberUpdatedState(toggle)
    if (failed) ErrorState(T.books.pageError, onRetry = { retry++ })
    else if (chapter == null) LoadingState()
    else Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { tap() } }, contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxSize(), contentPadding = PaddingValues(LocalPlezyDimens.current.screenPadding, 92.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(chapter.size) { i ->
                val block = chapter[i]
                if (block.image != null) {
                    PageImage(pages, index, pixels, Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 760.dp), block.image)
                } else {
                    val size = state.textSize + if (block.heading) 6 else 0
                    Text(block.text, color = PlezyColors.Text, fontSize = size.sp, lineHeight = (size * 1.55f).sp,
                        fontFamily = if (state.serif) FontFamily.Serif else FontFamily.SansSerif,
                        style = if (block.heading) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
