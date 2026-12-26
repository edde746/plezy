package com.edde746.plezy.ui.catalog

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.edde746.plezy.presentation.browse.placeholderKind
import com.edde746.plezy.presentation.ratings.RatingChip
import com.edde746.plezy.presentation.ratings.ratingChips
import com.edde746.plezy.trackers.ratings.withCommunityRatings
import com.edde746.plezy.ui.components.ArtworkPlaceholder
import com.edde746.plezy.presentation.browse.PlaceholderKind
import com.edde746.plezy.ui.focus.focusReach
import com.edde746.plezy.ui.focus.StayInViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.ExperimentalFoundationApi
import com.edde746.plezy.ui.detail.bleed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.catalog.CatalogCastMember
import com.edde746.plezy.catalog.CatalogItem
import com.edde746.plezy.catalog.toMediaItems
import com.edde746.plezy.image.Artwork
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.browse.HubIcon
import com.edde746.plezy.presentation.browse.HubUi
import com.edde746.plezy.presentation.catalog.CatalogDetailFact
import com.edde746.plezy.presentation.catalog.CatalogDetailLink
import com.edde746.plezy.presentation.catalog.CatalogDetailUiState
import com.edde746.plezy.presentation.catalog.CatalogLibraryCopy
import com.edde746.plezy.presentation.catalog.CatalogLibrarySection
import com.edde746.plezy.presentation.catalog.CatalogRelationEntry
import com.edde746.plezy.presentation.catalog.CatalogRequestAction
import com.edde746.plezy.presentation.explore.toCatalogCard
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.seerr.SeerrBlock
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.components.FoldingActionRow
import com.edde746.plezy.ui.components.RowAction
import com.edde746.plezy.ui.components.Badge
import com.edde746.plezy.ui.components.ButtonStyle
import com.edde746.plezy.ui.components.GroupRow
import com.edde746.plezy.ui.components.HubRow
import com.edde746.plezy.ui.components.IconButtonStyle
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.PlezyIconButton
import com.edde746.plezy.ui.components.PlezySurface
import com.edde746.plezy.ui.components.RowGroup
import com.edde746.plezy.ui.components.SectionTitle
import com.edde746.plezy.ui.components.ShelfRow
import com.edde746.plezy.ui.components.TextSheet
import com.edde746.plezy.ui.components.TimedToast
import com.edde746.plezy.ui.components.fadeStops
import com.edde746.plezy.ui.components.heroScrimStops
import com.edde746.plezy.ui.components.NarrowHero
import com.edde746.plezy.ui.components.rising
import dev.edde746.focus.FocusInto
import dev.edde746.focus.FocusMemory
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.focusRing
import dev.edde746.focus.rememberFocus
import dev.edde746.focus.rememberFocusMemory
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.image.LogoRecolour
import com.edde746.plezy.ui.image.RemoteImage
import com.edde746.plezy.ui.libraries.libraryIcon
import com.edde746.plezy.ui.navigation.NavigationBackdrop
import com.edde746.plezy.ui.navigation.ScrollEdgeScrim
import com.edde746.plezy.ui.navigation.UnderStatusBar
import com.edde746.plezy.ui.navigation.statusBarOverlap
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.ratings.BackendLogo
import com.edde746.plezy.ui.ratings.RatingLogo
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.time.Clock

/** What the catalog detail screen asks of its store and the app. */
class CatalogDetailIntents(
    val toggleWatchlist: () -> Unit,
    /** Opens the Seerr request sheet for the item. */
    val request: () -> Unit,
    val playTrailer: () -> Unit,
    val openLink: (String) -> Unit,
    val revealSpoilerTags: () -> Unit,
    val messageShown: () -> Unit,
    /** Opens another catalog title's detail (a relation, More like this). */
    val openItem: (CatalogItem) -> Unit,
    /** Opens a library's copy of the title (its media detail). */
    val openCopy: (CatalogLibraryCopy) -> Unit,
    /** Opens a cast member's Seerr person page ([CatalogDetailUiState.personRoute]). */
    val openPerson: (Route.SeerrPerson) -> Unit,
    /** Back, where the screen shows its own back button; null on TV. */
    val back: (() -> Unit)?,
)

/** A catalog title's detail ([route]) over [app]'s store. */
@Composable
fun CatalogDetailScreen(app: AppSession, route: Route.CatalogDetail, modifier: Modifier = Modifier) {
    val host = rememberCatalogDetailHost(app)
    val store = remember(app, route) { app.catalogDetail(route, host) } ?: return
    val state by store.state.collectAsState()
    val actions = rememberCatalogCardActions(app)
    val tv = LocalAppearance.current.tv
    val intents = remember(store, tv) {
        CatalogDetailIntents(
            toggleWatchlist = store::toggleWatchlist,
            request = {
                val current = store.state.value
                current.request?.takeIf { it.enabled }?.let { app.navigator.navigate(Route.SeerrRequest(it.tmdbId, current.item.kind, it.title)) }
            },
            playTrailer = store::playTrailer,
            openLink = store::openLink,
            revealSpoilerTags = store::revealSpoilerTags,
            messageShown = store::messageShown,
            openItem = actions.open,
            openCopy = { copy -> app.navigator.navigate(Route.MediaDetail(ServerId(checkNotNull(copy.item.serverId) { "library copy without a server" }), copy.item.id).seeded(copy.item)) },
            openPerson = { app.navigator.navigate(it) },
            back = if (tv) null else ({ app.navigator.back() }),
        )
    }
    val menu = remember { CatalogMenuState() }
    var message by remember { mutableStateOf<String?>(null) }
    CatalogMenuHost(menu, actions, onMessage = { message = it }, modifier) {
        CatalogDetailContent(state, intents, menu = menu)
        message?.let { text ->
            TimedToast(text, "catalogDetail.menuMessage", onShown = { message = null }, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalPlezyDimens.current.sectionSpacing))
        }
    }
}

/**
 * A catalog title's detail. Narrow windows ([NarrowPage]): one scrolling column, the
 * backdrop across the top fading into the page under the title (its clear logo, recoloured on light themes, else its
 * name), centred. Wide windows and TV ([WidePage]): the backdrop behind the whole screen, near the page's colour under
 * a details column at the start. Either way the headline ([Headline]: tagline, title, meta line and genres, the
 * actions — Watchlist, Request, Watch trailer, focus starting on the first —, the stats as badges, the overview folded
 * until opened), then the library availability, More like this, the related titles, the cast, the ratings and the
 * Information (facts, recommenders, schedule, crew, tags with "Show spoiler tags", the outbound links). The D-pad
 * walks them in that order. Until the detail has [settled][CatalogDetailUiState.settled] only the backdrop and the title
 * show: the lines, the actions and the sections come in together, at their place, so nothing that showed moves. The
 * store's one-off message shows at the foot. A long press on a card of More like this opens its [menu]. Harness names:
 * `catalogDetail.*`.
 */
@Composable
fun CatalogDetailContent(state: CatalogDetailUiState, intents: CatalogDetailIntents, modifier: Modifier = Modifier, menu: CatalogMenuState = remember { CatalogMenuState() }) {
    val firstAction = remember { FocusRequester() }
    val memory = rememberFocusMemory()
    val tv = LocalAppearance.current.tv
    Box(modifier.fillMaxSize().layoutProbe("catalogDetail", reportsFocus = false)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (tv || maxWidth >= WideLayoutWidth) {
                WidePage(state, intents, menu, memory, firstAction, maxWidth, maxHeight)
                BackButton(intents, memory)
            } else {
                // The picture reaches up under the status bar; the page keeps its place below it.
                val width = maxWidth
                val height = maxHeight
                UnderStatusBar {
                    Box(Modifier.fillMaxSize()) {
                        NarrowPage(state, intents, menu, memory, firstAction, width, height)
                        BackButton(intents, memory, IconButtonStyle.OVER_HERO)
                    }
                }
            }
        }
        state.message?.let { text ->
            TimedToast(text, "catalogDetail.message", onShown = intents.messageShown, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalPlezyDimens.current.sectionSpacing))
        }
    }
    // Focus starts on the first action that takes a press, else on the first library copy, and moves on to it again when
    // Request turns into a state (Requested, after the sheet sent one): never left on a status label. Until one is in,
    // the page holds it, so it never drops into the navigation meanwhile. A page come back to has it where it was left.
    val opening = remember { memory.lastFocused == null }
    val requestAtFirst = remember { state.request?.enabled }
    val toFirst = opening || state.request?.enabled != requestAtFirst
    RestoreFocus(memory, ready = !opening && state.settled, fallback = state.firstControl)
    FocusInto(firstAction, state.request?.enabled, ready = toFirst && state.firstControl != null)
}

/** Back over the page's top, below the status bar, in [style]. */
@Composable
private fun BackButton(intents: CatalogDetailIntents, memory: FocusMemory, style: IconButtonStyle = IconButtonStyle.TONAL) {
    val back = intents.back ?: return
    PlezyIconButton(
        PlezyIcons.ArrowBack,
        T.common.back,
        back,
        Modifier.padding(start = 12.dp, top = statusBarOverlap + 8.dp).control(memory, "catalogDetail.back"),
        style = style,
    )
}

/** A control's place in the page's focus [memory], under its harness name [probe]. */
private fun Modifier.control(memory: FocusMemory, probe: String): Modifier = rememberFocus(memory, probe).layoutProbe(probe)

/** The key of the control focus starts on: the first action that takes a press, else the first library copy. */
private val CatalogDetailUiState.firstControl: String?
    get() = when {
        !actionTakesPress -> (library as? CatalogLibrarySection.Copies)?.copies?.firstOrNull()?.takeIf { settled }?.let(::copyKey)
        watchlist != null -> WATCHLIST_PROBE
        request?.enabled == true -> REQUEST_PROBE
        else -> TRAILER_PROBE
    }

private fun copyKey(copy: CatalogLibraryCopy) = "copy/${copy.key}"

private const val WATCHLIST_PROBE = "catalogDetail.watchlist"
private const val REQUEST_PROBE = "catalogDetail.request"
private const val TRAILER_PROBE = "catalogDetail.trailer"

/** An action of the row takes a press (a status label doesn't). */
private val CatalogDetailUiState.actionTakesPress: Boolean
    get() = hasActions && (watchlist != null || request?.enabled == true || hasTrailer)

/** Windows at least this wide put the details in a column over a full-screen backdrop. */
private val WideLayoutWidth = 840.dp

/** The details' column on wide layouts is at most this wide. */
private val InfoMaxWidth = 560.dp

/** Room above the details for the back button laid over the page. */
private val BackButtonSpace = 68.dp

/**
 * Phones and narrow windows: one column. The backdrop across the top, its picture fading into the page's colour behind
 * the title, which sits centred where an iPhone has it ([NarrowHero]).
 */
@Composable
private fun NarrowPage(state: CatalogDetailUiState, intents: CatalogDetailIntents, menu: CatalogMenuState, memory: FocusMemory, firstAction: FocusRequester, width: Dp, height: Dp) {
    val dimens = LocalPlezyDimens.current
    val backdrop = state.item.backdropFor(with(LocalDensity.current) { width.roundToPx() })
    // Under the status bar ([statusBarOverlap]) the page keeps its place below it, the picture reaching up behind it.
    val overlap = statusBarOverlap
    val place = NarrowHero(width, height, overlap, BackButtonSpace)
    val head = if (backdrop != null) place.head else overlap + BackButtonSpace
    val slotFoot = head + NarrowHero.TITLE_SLOT
    // Behind the title: a logo from its box's top to the line under it; a name (also one standing in for a logo that
    // failed, on the slot's foot) from its top to its first line's foot.
    var logoFailed by remember(state.item.logoUrl) { mutableStateOf(false) }
    var nameHeight by remember { mutableIntStateOf(0) }
    val hasLogo = Artwork.fixed(state.item.logoUrl) != null
    val logo = hasLogo && !logoFailed
    val line = with(LocalDensity.current) { MaterialTheme.typography.headlineMedium.lineHeight.toDp() }
    val nameTop = if (!hasLogo) head else slotFoot - with(LocalDensity.current) { nameHeight.toDp() }.coerceAtLeast(line)
    val titleTop = if (logo) slotFoot - place.logoHeight else nameTop
    val titleFoot = if (logo) slotFoot + 14.dp else nameTop + line
    val scroll = rememberScrollState()
    val scrollBack = remember(scroll) { ScrollBackUp(scroll) }
    Column(Modifier.fillMaxSize().then(scrollBack.modifier).verticalScroll(scroll).padding(bottom = dimens.sectionSpacing * 2)) {
        Box(Modifier.fillMaxWidth()) {
            if (backdrop != null) NarrowBackdrop(backdrop, logo, titleTop, titleFoot, Modifier.fillMaxWidth().height(place.picture))
            Column(Modifier.fillMaxWidth().padding(top = head).padding(horizontal = dimens.screenPadding)) {
                Headline(
                    state, intents, memory, firstAction, centred = true, titleHeight = place.logoHeight, scrollBack = scrollBack, slot = NarrowHero.TITLE_SLOT,
                    nameModifier = Modifier.onSizeChanged { nameHeight = it.height }, onLogo = { logoFailed = !it },
                )
            }
        }
        if (state.settled) Body(state, intents, menu, memory, firstAction, width, Modifier.padding(top = dimens.sectionSpacing))
    }
    // The back button over the page: the column's top edge under it once the column has left its top.
    ScrollEdgeScrim({ scroll.canScrollBackward }, BackButtonSpace + overlap)
}

/**
 * Wide windows and TV: the backdrop behind the whole screen, near the page's colour under the details column and
 * clearing past it, fading into the page at the bottom; the details in a column at the start (at most [InfoMaxWidth]),
 * starting under the picture's top third. Focus landing on what is in view leaves the page where it is
 * ([StayInViewSpec]): the first action taking focus as the page settles never scrolls it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WidePage(state: CatalogDetailUiState, intents: CatalogDetailIntents, menu: CatalogMenuState, memory: FocusMemory, firstAction: FocusRequester, width: Dp, height: Dp) {
    val dimens = LocalPlezyDimens.current
    val reach = dimens.focusReach
    val infoWidth = (width - dimens.screenPadding * 2).coerceAtMost(InfoMaxWidth)
    val backdrop = state.item.backdropFor(with(LocalDensity.current) { width.roundToPx() })
    val scroll = rememberScrollState()
    val scrollBack = remember(scroll) { ScrollBackUp(scroll) }
    val platformScroll = LocalBringIntoViewSpec.current
    val stayInView = remember(platformScroll) { StayInViewSpec(platformScroll) }
    Box(Modifier.fillMaxSize()) {
        WideBackdrop(backdrop, dimens.screenPadding + infoWidth, softEdge = (width * 0.25f).coerceIn(200.dp, 400.dp), Modifier.fillMaxSize())
        CompositionLocalProvider(LocalBringIntoViewSpec provides stayInView) {
            Column(
                Modifier
                    .fillMaxSize()
                    .then(scrollBack.modifier)
                    .verticalScroll(scroll)
                    .padding(top = (height * 0.3f).coerceAtLeast(BackButtonSpace + statusBarOverlap), bottom = dimens.sectionSpacing * 2),
            ) {
                Column(Modifier.padding(start = dimens.screenPadding - reach).width(infoWidth + reach * 2).padding(horizontal = reach)) {
                    Headline(state, intents, memory, firstAction, centred = false, titleHeight = WideTitleHeight, scrollBack = scrollBack)
                }
                if (state.settled) Body(state, intents, menu, memory, firstAction, width, Modifier.padding(top = dimens.sectionSpacing))
            }
        }
        // TV has no back button over the page.
        if (intents.back != null) ScrollEdgeScrim({ scroll.canScrollBackward }, BackButtonSpace + statusBarOverlap)
    }
}

/**
 * A page's way back up as Up enters its actions ([Headline]): [modifier] goes on its scrolling column, before the scroll,
 * where it sees the page's keys and its viewport. [enteredByUp]: focus moves on the Up key held down now. [toActions]
 * scrolls up as far towards the top as keeps the actions, whose bottom is [actionsBottom] in the window, on screen; never
 * down.
 */
private class ScrollBackUp(private val scroll: ScrollState) {
    private var up = false
    private var viewportTop = 0f

    val modifier: Modifier = Modifier
        .onGloballyPositioned { viewportTop = it.positionInRoot().y }
        .onPreviewKeyEvent { event ->
            up = event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp
            false
        }

    fun enteredByUp(): Boolean = up.also { up = false }

    suspend fun toActions(actionsBottom: Float) {
        val keepsActions = (scroll.value + actionsBottom - viewportTop - scroll.viewportSize).roundToInt()
        scroll.animateScrollTo(keepsActions.coerceIn(0, scroll.value))
    }
}

/** The wide page's title box. */
private val WideTitleHeight = 140.dp

/**
 * Narrow windows: the backdrop, dimmed towards the page's colour under the status bar and behind the title, from
 * [titleTop] to [titleFoot] ([heroScrimStops]), where the title sits. Harness name `catalogDetail.backdrop`.
 */
@Composable
private fun NarrowBackdrop(url: String, logo: Boolean, titleTop: Dp, titleFoot: Dp, modifier: Modifier) {
    val page = MaterialTheme.colorScheme.background
    val statusBar = statusBarOverlap
    NavigationBackdrop(modifier.layoutProbe("catalogDetail.backdrop", reportsFocus = false)) {
        RemoteImage(url, contentDescription = null, modifier = Modifier.matchParentSize())
        Box(
            Modifier.matchParentSize().drawWithCache {
                val brush = Brush.verticalGradient(*heroScrimStops(page, size.height, statusBar.toPx(), titleTop.toPx(), titleFoot.toPx(), logo))
                onDrawBehind { drawRect(brush) }
            },
        )
    }
}

/**
 * Wide windows: the backdrop behind the whole page. From the start edge the picture stays near the page's colour as far
 * as the details' column reaches ([infoEnd]), then clears over [softEdge]; the bottom fades into the page.
 */
@Composable
private fun WideBackdrop(url: String?, infoEnd: Dp, softEdge: Dp, modifier: Modifier) {
    val page = MaterialTheme.colorScheme.background
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    NavigationBackdrop(modifier.layoutProbe("catalogDetail.backdrop", reportsFocus = false)) {
        if (url != null) RemoteImage(url, contentDescription = null, modifier = Modifier.matchParentSize())
        Box(
            Modifier.matchParentSize().drawWithCache {
                val end = (infoEnd + softEdge).toPx()
                val solid = infoEnd / (infoEnd + softEdge)
                val stops = fadeStops(page, 0f, solid, from = 0.96f, to = COLUMN_SCRIM) + fadeStops(page, solid, 1f, from = COLUMN_SCRIM)
                val across = if (rtl) Brush.horizontalGradient(*stops, startX = size.width, endX = size.width - end) else Brush.horizontalGradient(*stops, startX = 0f, endX = end)
                val acrossWidth = minOf(end, size.width)
                val acrossLeft = if (rtl) size.width - acrossWidth else 0f
                val bottomTop = size.height * 0.45f
                val bottom = Brush.verticalGradient(*arrayOf(0f to Color.Transparent) + fadeStops(page, 1f, 0.45f, from = 1f), startY = 0f, endY = size.height)
                onDrawBehind {
                    drawRect(across, topLeft = Offset(acrossLeft, 0f), size = Size(acrossWidth, size.height))
                    drawRect(bottom, topLeft = Offset(0f, bottomTop), size = Size(size.width, size.height - bottomTop))
                }
            },
        )
    }
}

/** How close to the page's colour the wide backdrop stays at the details' column's far edge. */
private const val COLUMN_SCRIM = 0.86f

/**
 * The title, the lines under it and the actions; [centred] on narrow windows. The title fills a box [titleHeight] tall
 * ([TitleArt]; with a [slot], a logo stands on its foot); the actions follow ([CatalogActions]), then the stats as badges and the overview, folded until opened.
 * A move Up onto the actions with the keyboard or a D-pad brings the page back towards its top ([ScrollBackUp]). Until the
 * detail has settled the title shows alone.
 */
@Composable
private fun Headline(
    state: CatalogDetailUiState,
    intents: CatalogDetailIntents,
    memory: FocusMemory,
    firstAction: FocusRequester,
    centred: Boolean,
    titleHeight: Dp,
    scrollBack: ScrollBackUp,
    slot: Dp? = null,
    nameModifier: Modifier = Modifier,
    onLogo: (Boolean) -> Unit = {},
) {
    val alignment = if (centred) Alignment.CenterHorizontally else Alignment.Start
    val textAlign = if (centred) TextAlign.Center else TextAlign.Start
    val scope = rememberCoroutineScope()
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = alignment) {
        TitleArt(state, centred, titleHeight, slot, nameModifier, onLogo)
        if (!state.settled) return@Column
        val muted = PlezyColors.TextMuted
        if (state.tagline != null || state.metaLine != null || state.genres != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = alignment) {
                state.tagline?.let { Text(it, style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic), color = muted, textAlign = textAlign) }
                state.metaLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = muted, textAlign = textAlign) }
                state.genres?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted, textAlign = textAlign) }
            }
        }
        if (state.hasActions) {
            val bottom = remember { floatArrayOf(0f) }
            val back = remember { arrayOfNulls<Job>(1) }
            CatalogActions(
                state, intents, memory, firstAction, centred,
                Modifier
                    .onGloballyPositioned { bottom[0] = it.positionInRoot().y + it.size.height }
                    .onFocusChanged {
                        back[0]?.cancel()
                        back[0] = if (it.hasFocus && keyboard && scrollBack.enteredByUp()) scope.launch { scrollBack.toActions(bottom[0]) } else null
                    },
            )
        }
        if (state.stats.isNotEmpty()) Badges(state.stats, centred, Modifier.layoutProbe("catalogDetail.stats", reportsFocus = false))
        state.overview?.let { FoldedText(state.title, it, OVERVIEW_LINES, "catalogDetail.overview", memory, textAlign) }
    }
}

/**
 * The title's art: its clear logo fitted in the box [height] tall (recoloured towards the theme's text on a light theme,
 * [LogoRecolour.TITLE]), or the name where there is none or it fails to load; [onLogo] hears whether it loaded. With a
 * [slot] (narrow windows, [NarrowHero]) the logo's place is that tall, the logo standing on its foot and reaching up out
 * of it; a name standing in for it stands there too. [nameModifier] goes to the name.
 */
@Composable
private fun TitleArt(state: CatalogDetailUiState, centred: Boolean, height: Dp, slot: Dp?, nameModifier: Modifier, onLogo: (Boolean) -> Unit) {
    val name = @Composable {
        Text(
            state.title,
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
            textAlign = if (centred) TextAlign.Center else TextAlign.Start,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = nameModifier.layoutProbe("catalogDetail.title"),
        )
    }
    val logo = Artwork.fixed(state.item.logoUrl)
    if (logo == null) {
        name()
        return
    }
    val align = if (centred) Alignment.BottomCenter else Alignment.BottomStart
    Box(if (slot != null) Modifier.fillMaxWidth().height(slot) else Modifier, contentAlignment = align) {
        RemoteImage(
            logo,
            contentDescription = state.title,
            modifier = Modifier.then(if (slot != null) Modifier.rising(height) else Modifier)
                .fillMaxWidth(if (centred) 0.8f else 1f).widthIn(max = InfoMaxWidth).height(height).layoutProbe("catalogDetail.logo"),
            contentScale = ContentScale.Fit,
            alignment = align,
            logo = LogoRecolour.TITLE,
            onResult = { _, loaded -> onLogo(loaded) },
            error = { Box(Modifier.fillMaxSize(), contentAlignment = align) { name() } },
        )
    }
}

/**
 * Watchlist, Request and Watch trailer, whichever apply, in a [FoldingActionRow]: the first and Request (the page's
 * own action) pills with their words, the first the primary one; Watch trailer a round button, folded into ⋮
 * (`catalogDetail.more`) where the width runs out. A title Seerr has or that is requested shows that state where
 * Request was, as a status label in the text colour ([StatusLabel]), never as a disabled button; Request is as wide as
 * its widest state so the actions beside it stay put when it turns into Requested. [first] goes on the first action
 * that takes a press. Harness name `catalogDetail.actions`.
 */
@Composable
private fun CatalogActions(state: CatalogDetailUiState, intents: CatalogDetailIntents, memory: FocusMemory, first: FocusRequester, centred: Boolean, modifier: Modifier) {
    class Pill(val action: RowAction, val enabled: Boolean = true, val widthOf: List<String> = emptyList(), val busy: Boolean = false)
    val pills = buildList {
        state.watchlist?.let { add(Pill(RowAction(if (it.onWatchlist == true) PlezyIcons.Bookmark else PlezyIcons.BookmarkBorder, it.label, WATCHLIST_PROBE, onClick = intents.toggleWatchlist), busy = it.busy)) }
        state.request?.let { add(Pill(RowAction(requestIcon(it.blocked), it.label, REQUEST_PROBE, onClick = intents.request), it.enabled, it.states.map(CatalogRequestAction::label))) }
    }
    val firstPill = pills.indexOfFirst { it.enabled }
    // With no pill that takes a press, focus starts on Watch trailer.
    val trailer = if (state.hasTrailer) {
        RowAction(PlezyIcons.Trailer, T.explore.detail.watchTrailer, TRAILER_PROBE, (if (firstPill < 0) Modifier.focusRequester(first) else Modifier).rememberFocus(memory, TRAILER_PROBE), onClick = intents.playTrailer)
    } else {
        null
    }
    val labelled = pills.ifEmpty { listOfNotNull(trailer?.let { Pill(it) }) }
    if (labelled.isEmpty()) return
    val fold = if (pills.isEmpty()) emptyList() else listOfNotNull(trailer)
    FoldingActionRow("catalogDetail.actions", fold, "catalogDetail.more", modifier, centred = centred) {
        labelled.forEachIndexed { index, pill ->
            val action = pill.action
            val style = if (index == 0) ButtonStyle.PRIMARY else ButtonStyle.SECONDARY
            WidestLabel(pill.widthOf, style, action.icon) {
                if (pill.enabled) {
                    PlezyButton(
                        action.label,
                        action.onClick,
                        action.modifier.then(if (index == firstPill) Modifier.focusRequester(first) else Modifier).control(memory, action.probe),
                        style = style,
                        icon = action.icon,
                        busy = pill.busy,
                    )
                } else {
                    StatusLabel(action.label, action.icon, centred, Modifier.layoutProbe(action.probe, reportsFocus = false))
                }
            }
        }
    }
}

/**
 * A state shown in an action's place (Available, Requested): its icon and words in the text colour, from the place's
 * start edge where a pill's icon would start or, in a [centred] row, in the place's centre; vertically centred in the
 * row; not a control.
 */
@Composable
private fun StatusLabel(text: String, icon: ImageVector, centred: Boolean, modifier: Modifier) {
    Row(
        modifier.fillMaxHeight().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp),
        horizontalArrangement = if (centred) Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(20.dp), tint = PlezyColors.Text)
        Text(text, style = MaterialTheme.typography.labelLarge, color = PlezyColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * [button] at least as wide as a [style] button with [icon] and the widest of [labels], so its width holds while its
 * label changes among them. The buttons it measures are never placed, and neither accessibility nor focus finds them.
 */
@Composable
private fun WidestLabel(labels: List<String>, style: ButtonStyle, icon: ImageVector, button: @Composable () -> Unit) {
    if (labels.isEmpty()) return button()
    Layout(
        contents = listOf(
            { labels.forEach { PlezyButton(it, {}, Modifier.clearAndSetSemantics {}, style = style, icon = icon, enabled = false) } },
            button,
        ),
    ) { (sizes, shown), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = sizes.maxOf { it.measure(loose).width }.coerceIn(constraints.minWidth, constraints.maxWidth)
        val placeable = shown.single().measure(constraints.copy(minWidth = width))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

/** Request's symbol, or its state's when the title can't be requested. */
private fun requestIcon(blocked: SeerrBlock?): ImageVector = when (blocked) {
    null -> PlezyIcons.Add
    SeerrBlock.AVAILABLE, SeerrBlock.PARTIALLY_AVAILABLE -> PlezyIcons.CheckCircle
    SeerrBlock.PROCESSING, SeerrBlock.REQUESTED -> PlezyIcons.Schedule
    SeerrBlock.FAILED -> PlezyIcons.ErrorOutline
    SeerrBlock.BLOCKLISTED -> PlezyIcons.Block
}

/**
 * Below the headline: the library availability, More like this, the related titles, the cast, the ratings and the
 * Information.
 */
@Composable
private fun Body(state: CatalogDetailUiState, intents: CatalogDetailIntents, menu: CatalogMenuState, memory: FocusMemory, firstAction: FocusRequester, width: Dp, modifier: Modifier) {
    val dimens = LocalPlezyDimens.current
    val padded = Modifier.padding(horizontal = dimens.screenPadding)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(dimens.sectionSpacing)) {
        if (state.library != CatalogLibrarySection.SaidByStatus) Box(padded) { Library(state.library, memory, firstAction.takeUnless { state.actionTakesPress }, intents.openCopy) }
        if (state.related.isNotEmpty()) Related(state, menu, memory, intents.openItem)
        if (state.relations.isNotEmpty()) Section(T.explore.detail.relatedTitles, padded) { Relations(state.relations, memory, width - dimens.screenPadding * 2, intents.openItem) }
        if (state.cast.isNotEmpty()) Section(state.castTitle, padded) { Cast(state, memory, intents.openPerson) }
        val ratings = remember(state.ratings, state.communityRatings) { ratingChips(withCommunityRatings(state.ratings, state.communityRatings)) }
        if (ratings.isNotEmpty()) Section(T.explore.detail.ratings, padded) { RatingBadges(ratings) }
        Information(state, intents, memory, padded)
    }
}

/**
 * The information block: the background, the facts, the recommenders, the schedule, the crew, the tags
 * (spoilers behind "Show spoiler tags") and the outbound links, each a label in a column of its own then its value.
 * The facts through the crew are one stop for the keyboard and the remote ([FactsStop]), so Down from the cast still
 * reaches the foot of a page whose information holds nothing that takes a press.
 */
@Composable
private fun Information(state: CatalogDetailUiState, intents: CatalogDetailIntents, memory: FocusMemory, modifier: Modifier) {
    Column(modifier.layoutProbe("catalogDetail.information", reportsFocus = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.background?.let { InformationRow(T.explore.detail.background) { FoldedText(T.explore.detail.background, it, OVERVIEW_LINES, "catalogDetail.background", memory, TextAlign.Start, stop = true) } }
        if (state.facts.isNotEmpty() || state.recommenders.isNotEmpty() || state.schedule.isNotEmpty() || state.crew.isNotEmpty()) {
            FactsStop(memory) {
                for (fact in state.facts) InformationRow(fact.label) { Text(fact.value, style = MaterialTheme.typography.bodyMedium) }
                for (recommender in state.recommenders) {
                    InformationRow(recommender.text) { recommender.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) } }
                }
                if (state.schedule.isNotEmpty()) InformationRow(T.explore.detail.schedule) { Badges(state.schedule, centred = false) }
                for (fact in state.crew) InformationRow(fact.label) { Text(fact.value, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        state.tags?.let { tags ->
            InformationRow(T.explore.detail.tags) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (tags.visible.isNotEmpty()) Badges(tags.visible, centred = false)
                    if (tags.canRevealSpoilers) {
                        PlezyButton(T.explore.detail.revealSpoilerTags, intents.revealSpoilerTags, Modifier.control(memory, "catalogDetail.revealSpoilers"), icon = PlezyIcons.Visibility)
                    }
                }
            }
        }
        if (state.watchOnLinks.isNotEmpty()) InformationRow(T.explore.detail.watchOn) { Links(state.watchOnLinks, memory, intents.openLink) }
        if (state.links.isNotEmpty()) InformationRow(T.explore.detail.links) { Links(state.links, memory, intents.openLink) }
    }
}

/** A line of the information block: [label] in a column of its own, then [value], the label on the value's first line. */
@Composable
private fun InformationRow(label: String, value: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = PlezyColors.TextMuted, modifier = Modifier.width(112.dp).alignByBaseline())
        Box(Modifier.weight(1f).alignByBaseline()) { value() }
    }
}

/**
 * Plain lines of the information block as one stop for the keyboard and the remote (on a touch screen none, as the
 * cast's portraits): the page scrolls to it, its ring [FactsInset] past its words, which stay in line with the other
 * sections'. Left and Right stay on it; Up and Down leave it. Harness name `catalogDetail.facts`.
 */
@Composable
private fun FactsStop(memory: FocusMemory, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .bleed(FactsInset)
            .control(memory, "catalogDetail.facts")
            .readingStop()
            .padding(horizontal = FactsInset, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** A focus stop for the keyboard and the remote that takes no press: the page scrolls to it. */
@Composable
private fun Modifier.readingStop(): Modifier = focusRing(RoundedCornerShape(12.dp))
    .focusProperties {
        left = FocusRequester.Cancel
        right = FocusRequester.Cancel
    }
    .focusable(enabled = LocalInputModeManager.current.inputMode != InputMode.Touch)

/** The facts' ring's room past their words, outside the column the sections line up in. */
private val FactsInset = 12.dp

/** A section: its [title] over its content. */
@Composable
private fun Section(title: String, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LocalPlezyDimens.current.shelfHeaderGap)) {
        SectionTitle(title)
        content()
    }
}

/** [labels] as badges, wrapping; [centred] on narrow windows. */
@Composable
private fun Badges(labels: List<String>, centred: Boolean, modifier: Modifier = Modifier) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp, if (centred) Alignment.CenterHorizontally else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (label in labels) Badge(label)
    }
}

/**
 * The scores ([ratingChips]), each a badge: its source's logo (named for a screen reader) and its value as the source
 * writes it, or a star and the source's name with the score; the votes after it where the source counts them.
 */
@Composable
private fun RatingBadges(chips: List<RatingChip>) {
    FlowRow(
        Modifier.layoutProbe("catalogDetail.ratings", reportsFocus = false),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (chip in chips) {
            val spoken = if (chip.icon != null) "${chip.sourceLabel} ${chip.label}" else chip.label
            Badge(chip.label, Modifier.clearAndSetSemantics { contentDescription = spoken }) {
                val icon = chip.icon
                if (icon != null) {
                    RatingLogo(icon, Modifier.size(RatingMark * icon.aspect.toFloat(), RatingMark))
                } else {
                    Icon(PlezyIcons.Star, null, Modifier.size(RatingMark))
                }
            }
        }
    }
}

/** A score's logo's height in its badge. */
private val RatingMark = 14.dp

/** How many lines the overview and the background show until opened. */
private const val OVERVIEW_LINES = 4

/**
 * Text folded to [lines] lines; one that fits them is plain text and takes no focus, unless it is a [stop] for the
 * keyboard and the remote (the background, at the foot of a page that may hold nothing else to scroll to). A press
 * (Select, a tap, a click) unfolds a longer one or folds it again; on TV it opens it whole in a sheet titled [title]
 * instead, as a page can't scroll through text taller than the screen. Its inset lies outside the column: the words
 * line up with the title above.
 */
@Composable
private fun FoldedText(title: String, text: String, lines: Int, probe: String, memory: FocusMemory, textAlign: TextAlign, stop: Boolean = false) {
    val tv = LocalAppearance.current.tv
    var open by remember(text) { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    val unfolded = open && !tv
    val modifier = Modifier.fillMaxWidth().bleed(FoldedTextInset).control(memory, probe)
    val words = @Composable {
        Text(
            text,
            Modifier.padding(FoldedTextInset),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = textAlign,
            maxLines = if (unfolded) Int.MAX_VALUE else lines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!unfolded) overflows = it.hasVisualOverflow },
        )
    }
    if (overflows) {
        PlezySurface(onClick = { open = !open }, modifier = modifier, color = Color.Transparent, grows = false) { words() }
    } else {
        Box(if (stop) modifier.readingStop() else modifier) { words() }
    }
    if (tv && open) TextSheet(title, text, probe) { open = false }
}

/** The folded text's room around its words inside its press highlight. */
private val FoldedTextInset = 4.dp

private fun gridColumns(width: Dp, count: Int): Int {
    val fits = when {
        width >= 1100.dp -> 3
        width >= 700.dp -> 2
        else -> 1
    }
    return fits.coerceAtMost(count).coerceAtLeast(1)
}

@Composable
private fun Links(links: List<CatalogDetailLink>, memory: FocusMemory, open: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (link in links) PlezyButton(link.label, { open(link.url) }, Modifier.rememberFocus(memory, "link/${link.url}"), icon = PlezyIcons.OpenInNew, style = ButtonStyle.SECONDARY)
    }
}

/**
 * Where the title is in the libraries: checking, not there, couldn't check, or the copies ([onOpen] opens one), each
 * with its library's kind icon and its server software's mark, the first taking [first]. Not shown where the Available
 * status says it ([CatalogLibrarySection.SaidByStatus]).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Library(section: CatalogLibrarySection, memory: FocusMemory, first: FocusRequester?, onOpen: (CatalogLibraryCopy) -> Unit) {
    val muted = PlezyColors.TextMuted
    Box(Modifier.layoutProbe("catalogDetail.library", reportsFocus = false)) {
        when (section) {
            CatalogLibrarySection.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                LoadingIndicator(Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(T.explore.checkingLibrary, style = MaterialTheme.typography.bodyMedium, color = muted)
            }
            CatalogLibrarySection.NotInLibrary -> Note(T.explore.notInLibrary, PlezyIcons.Info, muted)
            CatalogLibrarySection.SaidByStatus -> Unit
            is CatalogLibrarySection.Unchecked -> Note(section.text, PlezyIcons.CloudOff, muted)
            is CatalogLibrarySection.Copies -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(T.explore.inTheseLibraries, style = MaterialTheme.typography.titleMedium)
                RowGroup {
                    // Keyed by copy: a merge that adds or reorders copies keeps focus on the copy that had it.
                    section.copies.forEachIndexed { index, copy ->
                        key(copy.key) {
                            GroupRow(
                                copy.title,
                                onClick = { onOpen(copy) },
                                (if (index == 0 && first != null) Modifier.focusRequester(first) else Modifier).rememberFocus(memory, copyKey(copy)).layoutProbe("catalogDetail.copy.$index"),
                                subtitle = copy.subtitle,
                                icon = libraryIcon(copy.libraryKind),
                                trailing = { BackendLogo(copy.backend, Modifier.layoutProbe("catalogDetail.copy.$index.server", reportsFocus = false), size = 20.dp, tint = PlezyColors.MutedContent) },
                            )
                        }
                    }
                }
                section.uncheckedNote?.let { Note(it, PlezyIcons.CloudOff, muted) }
            }
        }
    }
}

@Composable
private fun Note(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, Modifier.size(18.dp), tint = color)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

/**
 * The cast as a row of round portraits with the name and the character or role under each; each one a stop for the
 * keyboard and the remote (the ring on the portrait), the row scrolling to keep it in view. A member with a person page
 * ([CatalogDetailUiState.personRoute]: a Seerr title's) is a button that opens it; the others take no press.
 */
@Composable
private fun Cast(state: CatalogDetailUiState, memory: FocusMemory, openPerson: (Route.SeerrPerson) -> Unit) {
    ShelfRow(
        title = state.castTitle,
        items = state.cast.indices.toList(),
        // By place: two characters can share a name and a role.
        key = { it },
        header = {},
        contentPadding = PaddingValues(vertical = 4.dp),
        spacing = 12.dp,
    ) { _, index ->
        val member = state.cast[index]
        val interactions = remember { MutableInteractionSource() }
        val focused by interactions.collectIsFocusedAsState()
        // Focusable for the D-pad and keys only: on a touch screen, focus handed back to the page (a sheet over it
        // closing) would land on the first card and scroll the page to it. A button is, as every clickable is.
        val keys = LocalInputModeManager.current.inputMode != InputMode.Touch
        val person = state.personRoute(index)
        Column(
            Modifier
                .width(96.dp)
                .control(memory, "catalogDetail.cast.$index")
                .semantics(mergeDescendants = true) {}
                .then(
                    if (person != null) {
                        Modifier.clickable(interactionSource = interactions, indication = null, role = Role.Button) { openPerson(person) }
                    } else {
                        Modifier.focusable(enabled = keys, interactionSource = interactions)
                    },
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RemoteImage(
                member.imageUrl,
                contentDescription = null,
                Modifier.size(80.dp).focusRing(CircleShape, focused).clip(CircleShape),
                blank = PlezyColors.SurfaceHigh,
                error = { ArtworkPlaceholder(PlaceholderKind.PERSON) },
            )
            Spacer(Modifier.height(6.dp))
            Text(member.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            member.secondary?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = PlezyColors.MutedContent, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Franchise relations as tiles (small poster, how it relates, `title • year`), in columns as the facts are. */
@Composable
private fun Relations(relations: List<CatalogRelationEntry>, memory: FocusMemory, width: Dp, open: (CatalogItem) -> Unit) {
    val columns = gridColumns(width, relations.size)
    val tileWidth = (width - 12.dp * (columns - 1)) / columns
    val posterPx = with(LocalDensity.current) { 40.dp.roundToPx() }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        relations.forEachIndexed { index, relation ->
            PlezySurface(onClick = { open(relation.item) }, modifier = Modifier.width(tileWidth).rememberFocus(memory, "relation/$index"), shape = MaterialTheme.shapes.medium, grows = false) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RemoteImage(
                        relation.item.posterFor(posterPx),
                        contentDescription = null,
                        Modifier.width(40.dp).height(60.dp).clip(MaterialTheme.shapes.extraSmall),
                        blank = PlezyColors.SurfaceHigh,
                        error = { ArtworkPlaceholder(placeholderKind(relation.item.kind)) },
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(relation.label, style = MaterialTheme.typography.labelSmall, color = PlezyColors.MutedContent)
                        Spacer(Modifier.height(2.dp))
                        Text(relation.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(PlezyIcons.ChevronRight, contentDescription = null, Modifier.size(18.dp), tint = LocalContentColor.current.copy(alpha = 0.5f))
                }
            }
        }
    }
}

/** More like this: the related titles as a shelf of catalog cards, a long press opening a card's [menu]. */
@Composable
private fun Related(state: CatalogDetailUiState, menu: CatalogMenuState, memory: FocusMemory, open: (CatalogItem) -> Unit) {
    val posterPx = with(LocalDensity.current) { 200.dp.roundToPx() }
    val items = remember(state.related) { state.related.toMediaItems() }
    val hub = remember(items, posterPx) {
        val now = Clock.System.now()
        HubUi(
            id = "catalog-related:${state.item.source.id}:${state.item.identityKey}",
            title = T.discover.moreLikeThis,
            items = items.mapNotNull { it.toCatalogCard(now, posterPx, 0) },
            shape = CardShape.POSTER,
            icon = HubIcon.THUMB_UP,
        )
    }
    HubRow(
        hub,
        LocalAppearance.current,
        cardModifier = { Modifier.rememberFocus(memory, "related/${it.id}").then(menu.cardModifier(it.id)) },
        onCardClick = { card -> items.catalogItemOf(card.id)?.let(open) },
        onCardLongClick = { card -> items.catalogItemOf(card.id)?.let { menu.open(it, card.id) } },
    )
}
