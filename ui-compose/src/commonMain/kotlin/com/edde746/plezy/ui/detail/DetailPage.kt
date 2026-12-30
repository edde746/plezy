package com.edde746.plezy.ui.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.edde746.plezy.presentation.browse.HubUi
import com.edde746.plezy.presentation.detail.DetailHeroUi
import com.edde746.plezy.presentation.detail.MediaDetailUiState
import com.edde746.plezy.presentation.detail.SectionLoad
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.cast.CastButton
import com.edde746.plezy.ui.cast.castInTopBar
import com.edde746.plezy.ui.components.ActionRow
import com.edde746.plezy.ui.components.CyclingBackdrop
import com.edde746.plezy.ui.components.HubRow
import com.edde746.plezy.ui.components.RowInset
import com.edde746.plezy.ui.components.SectionTitle
import com.edde746.plezy.ui.components.IconButtonStyle
import com.edde746.plezy.ui.components.NarrowHero
import com.edde746.plezy.ui.components.fadeStops
import com.edde746.plezy.ui.components.heroScrimStops
import dev.edde746.focus.FocusMemory
import com.edde746.plezy.ui.focus.StayInViewSpec
import com.edde746.plezy.ui.focus.focusReach
import dev.edde746.focus.rememberFocus
import com.edde746.plezy.ui.navigation.NavigationBackdrop
import com.edde746.plezy.ui.navigation.ScrollEdgeScrim
import com.edde746.plezy.ui.navigation.extendStart
import com.edde746.plezy.ui.navigation.navigationInset
import com.edde746.plezy.ui.navigation.statusBarOverlap
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors
import com.edde746.plezy.ui.theme.contentDirection
import kotlinx.coroutines.launch

/** Room above the details for the back button laid over the page. */
internal val BackButtonSpace = 68.dp

/** Windows at least this wide put the details and the episodes side by side over a full-screen backdrop. */
internal val WideLayoutWidth = 840.dp

/**
 * On wide layouts the details' text (the title, the metadata line, the track status, the overview, the information) is
 * at most this wide, so its lines stay readable; a show's details' column is too until its episodes reach
 * [EpisodesMaxWidth]. The rows (cast, extras, related hubs) fill the column. Past [WideTextFrom] it is
 * [WideInfoMaxWidth].
 */
private val InfoMaxWidth = 560.dp

/** The details' text's width cap once the page's usable width passes [WideTextFrom] (a 1440p screen at 100 %). */
private val WideInfoMaxWidth = 720.dp

/** The page's usable width past which the details' text may be [WideInfoMaxWidth] wide. */
private val WideTextFrom = 2000.dp

/**
 * The episodes' column on wide windows grows to this width; on a wider page it grows on to half the page's usable
 * width, its rows larger ([WideColumns.largeRows]).
 */
private val EpisodesMaxWidth = 960.dp

/** The space between a show's details and its episodes on wide windows. */
private val ColumnsGap = 48.dp

/**
 * The wide page's columns, in a page [usable] wide (inside the screen's padding): [details] (the details' column),
 * [text] (at most [InfoMaxWidth], [WideInfoMaxWidth] past [WideTextFrom]) and a show's [episodes] (none for a movie).
 */
internal data class WideColumns(val details: Dp, val text: Dp, val episodes: Dp) {
    /** The episodes' column has passed [EpisodesMaxWidth]: its rows have larger thumbnails and a longer overview. */
    val largeRows: Boolean get() = episodes > EpisodesMaxWidth
}

/**
 * A movie's details' column fills [usable], its text at most the cap. A show's text column starts at 40 % of
 * [usable] (340 dp to the cap); its episodes take the rest past [ColumnsGap], up to [EpisodesMaxWidth] or, wider, half
 * of [usable]; its details take what the episodes leave.
 */
internal fun wideColumns(usable: Dp, series: Boolean): WideColumns {
    val textMax = if (usable > WideTextFrom) WideInfoMaxWidth else InfoMaxWidth
    if (!series) return WideColumns(details = usable, text = usable.coerceAtMost(textMax), episodes = 0.dp)
    val base = (usable * 0.4f).coerceIn(340.dp, textMax)
    val episodes = (usable - base - ColumnsGap).coerceAtMost(maxOf(EpisodesMaxWidth, usable * 0.5f))
    val details = usable - ColumnsGap - episodes
    return WideColumns(details, details.coerceAtMost(textMax), episodes)
}

/** The logo's largest height in the details' column of wide windows. */
private val WideLogoHeight = 160.dp

/** Between the narrow page's title and each line under it. */
private val HeadlineGap = 14.dp

/**
 * Phones and narrow windows: one list. The backdrop across the top (the poster where there is none), fading into the
 * page; the title (where an iPhone has it: [NarrowHero]), the metadata line, the ratings and the actions centred under it, the track status and the overview; then a show's season chips and the season's episode
 * rows, the cast, the extras, the related hubs (their View all opening the hub's grid) and the information. Beside a
 * rail the list reaches under it, so the backdrop runs to the window's edge. Up to the actions (from the overview or a
 * row below) scrolls the page back to its top. A deep link's episode or season is scrolled to the middle and focused
 * once ([MediaDetailUiState.initialFocus]). Once the title has scrolled under the back button the bar over the top
 * shows it ([TitleBar]). Until the action row's buttons are known ([MediaDetailUiState.actionsReady]) only the
 * backdrop and the title show: the rest comes in together then. A show's episodes and the sections below them come in
 * together once its first episode list has ([MediaDetailUiState.episodesPending]), the chips and the rows at their
 * size, so nothing below them moves. Harness name of the list `detail.list`.
 */
@Composable
internal fun NarrowPage(state: MediaDetailUiState, hero: DetailHeroUi, focus: FocusMemory, intents: DetailIntents, width: Dp, height: Dp) {
    val dimens = LocalPlezyDimens.current
    // Under the status bar ([statusBarOverlap]) the page keeps its place below it, the picture reaching up behind it.
    val overlap = statusBarOverlap
    val pictured = hero.backdrops.isNotEmpty() || hero.poster != null
    val place = NarrowHero(width, height, overlap, BackButtonSpace, pictured)
    val box = DpSize((width - dimens.screenPadding * 2) * 0.8f, place.logoHeight)
    // Behind the title: a logo from its box's top to the metadata line; a name (also one standing in for a logo that
    // failed, on the slot's foot) from its top to its first line's foot.
    var logoFailed by remember(hero.logo) { mutableStateOf(false) }
    var nameHeight by remember { mutableIntStateOf(0) }
    val logo = hero.logo != null && !logoFailed
    val line = with(LocalDensity.current) { titleStyle().lineHeight.toDp() }
    val nameTop = if (hero.logo == null) place.head else place.slotFoot - with(LocalDensity.current) { nameHeight.toDp() }.coerceAtLeast(line)
    val titleTop = if (logo) place.slotFoot - place.logoHeight else nameTop
    val titleFoot = if (logo) place.slotFoot + HeadlineGap else nameTop + line
    val inset = navigationInset
    val list = rememberLazyListState()
    val thumbnailWidth = listThumbnailWidth()
    val section = Modifier.fillMaxWidth().padding(horizontal = dimens.screenPadding)
    var titleHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    // A page that scrolls, but not far enough for its title to go all the way under the bar ([TitleBar]), gets that room
    // at its foot, so the bar never rests half shown; a page that fits doesn't scroll, and its bar never shows.
    var titleRoom by remember { mutableIntStateOf(0) }
    val footPadding by rememberUpdatedState(with(density) { (dimens.sectionSpacing * 2).roundToPx() })
    val fullyUnder by rememberUpdatedState(with(density) { (place.head - overlap - BackButtonSpace + TitleBarFade).roundToPx() } + titleHeight)
    LaunchedEffect(list) {
        snapshotFlow {
            val info = list.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            when {
                last == null -> null
                // The hero gone: the page reaches past the title's room by itself (the room never scrolls it out).
                list.firstVisibleItemIndex > 0 -> 0
                // How far the page scrolls without the room, while both its top and its end are in view.
                last.index == info.totalItemsCount - 1 -> {
                    val reach = list.firstVisibleItemScrollOffset + last.offset + last.size + footPadding - info.viewportEndOffset
                    if (reach <= 0) 0 else (fullyUnder - reach).coerceAtLeast(0)
                }
                // Its end out of view: it reaches at least this far, past the title's room when it is long.
                list.firstVisibleItemScrollOffset + last.offset + last.size - info.viewportEndOffset >= fullyUnder -> 0
                else -> null
            }
        }.collect { if (it != null) titleRoom = it }
    }
    InitialDetailFocus(state, list, focus, firstRow = 2)
    LazyColumn(
        Modifier.fillMaxSize().extendStart(inset).layoutProbe("detail.list", reportsFocus = false),
        state = list,
        contentPadding = PaddingValues(start = inset, bottom = with(density) { (footPadding + titleRoom).toDp() }),
    ) {
        item(key = "hero") {
            Box(Modifier.fillMaxWidth()) {
                if (pictured) NarrowBackdrop(hero, logo, titleTop, titleFoot, Modifier.fillMaxWidth().height(place.picture))
                Column(
                    Modifier.fillMaxWidth().padding(top = place.head).padding(horizontal = dimens.screenPadding),
                    verticalArrangement = Arrangement.spacedBy(HeadlineGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Headline(
                        state, hero, focus, intents, centred = true, box, scrollToTop = { list.animateScrollToItem(0) },
                        titleModifier = Modifier.onSizeChanged { titleHeight = it.height }, slot = place.slot,
                        nameModifier = Modifier.onSizeChanged { nameHeight = it.height }, onLogo = { logoFailed = !it },
                    )
                }
            }
        }
        if (!state.actionsReady || state.episodesPending) return@LazyColumn
        if (state.episodes != null) {
            if (state.seasons.isNotEmpty()) {
                item(key = "seasons") {
                    SeasonChips(state, focus, intents.store::selectSeason, intents.openSeasonMenu, inset = dimens.screenPadding, Modifier.padding(top = dimens.sectionSpacing, bottom = 4.dp))
                }
            } else {
                item(key = "episodes.title") { SectionTitle(T.libraries.groupings.episodes, section.padding(top = dimens.sectionSpacing, bottom = dimens.shelfHeaderGap)) }
            }
            val episodes = state.episodes!!
            if (episodes.load == SectionLoad.CONTENT) {
                items(episodes.rows, key = { "ep:${it.id}" }) { row ->
                    EpisodeRow(row, focus, intents, thumbnailWidth, Modifier.padding(horizontal = dimens.screenPadding - RowInset))
                }
                item(key = "episodes.tail") { EpisodesTail(state, intents, section) }
            } else {
                item(key = "episodes.state") { EpisodesState(state, intents, section) }
            }
        }
        sections(state, focus, intents, section)
    }
    // The back button over the page: the list's top edge under it once the list has left its top.
    ScrollEdgeScrim({ list.canScrollBackward }, overlap + BackButtonSpace)
    TitleBar(hero.title, overlap) {
        // How far the title's foot has gone up under the bar, over TitleBarFade: 0 still below it, 1 gone under it.
        if (list.firstVisibleItemIndex > 0) return@TitleBar 1f
        with(density) { (list.firstVisibleItemScrollOffset - (place.head - overlap - BackButtonSpace).toPx() - titleHeight) / TitleBarFade.toPx() }.coerceIn(0f, 1f)
    }
}

/** How far the page scrolls while the title bar fades in. */
private val TitleBarFade = 40.dp

/**
 * The bar over a narrow page's top, behind Back (and the cast button on phones): the item's [title] on the bar's colour,
 * shown as much as [shown] says (0 to 1: fading in as the page's own title scrolls under it), so the page still says what
 * it is once its title is gone. The colour comes over the first half, covering the page's title, the bar's title over
 * the second, so the two titles never show at once. Laid over the list, nothing under it moves; its colour reaches up
 * behind the status bar where the page does ([overlap]). Harness name `detail.titleBar`.
 */
@Composable
private fun TitleBar(title: String, overlap: Dp, shown: () -> Float) {
    val current by rememberUpdatedState(shown)
    val visible by remember { derivedStateOf { current() > 0f } }
    if (!visible) return
    val inset = navigationInset
    val room = BackButtonPadding * 2 + LocalPlezyDimens.current.iconButtonSize
    Box(
        Modifier
            .fillMaxWidth()
            .height(overlap + BackButtonSpace)
            .extendStart(inset)
            .graphicsLayer { alpha = (shown() * 2).coerceAtMost(1f) }
            .background(PlezyColors.Surface)
            .layoutProbe("detail.titleBar", reportsFocus = false),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            title,
            Modifier.padding(start = inset + room, end = room, top = overlap).graphicsLayer { alpha = (shown() * 2 - 1).coerceAtLeast(0f) },
            style = MaterialTheme.typography.titleLarge.contentDirection(),
            color = PlezyColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** What follows the episodes on both layouts: the cast, the extras, the related hubs and the information. */
private fun LazyListScope.sections(state: MediaDetailUiState, focus: FocusMemory, intents: DetailIntents, section: Modifier) {
    if (state.cast.isNotEmpty()) item(key = "cast") { CastShelf(state.cast, focus, intents, Modifier.padding(top = LocalPlezyDimens.current.sectionSpacing)) }
    if (state.extras.isNotEmpty()) item(key = "extras") { ExtrasShelf(state.extras, focus, intents, Modifier.padding(top = LocalPlezyDimens.current.sectionSpacing)) }
    items(state.related, key = { "hub:${it.id}" }) { hub -> RelatedHub(hub, state.actions.more, focus, intents, Modifier.padding(top = LocalPlezyDimens.current.sectionSpacing)) }
    if (state.info.isNotEmpty()) item(key = "info") { Information(state.info, section.padding(top = LocalPlezyDimens.current.sectionSpacing), focus = focus, personRoute = intents.store::personRoute) }
}

/**
 * A related hub (the collection, similar titles, more with the cast) as a shelf: a card opens its detail, its menu is
 * the title's media menu, and See all (TV: the row's last card, remembered as the cards are, so Back from the grid
 * comes back to it) opens the hub's grid ([MediaDetailStore.relatedHubRoute]).
 */
@Composable
internal fun RelatedHub(hub: HubUi, menus: Boolean, focus: FocusMemory, intents: DetailIntents, modifier: Modifier = Modifier) {
    HubRow(
        hub,
        LocalAppearance.current,
        modifier,
        cardModifier = { Modifier.rememberFocus(focus, "${hub.id}/${it.id}") },
        seeAllModifier = Modifier.rememberFocus(focus, "seeAll:${hub.id}"),
        onCardClick = { intents.navigate(intents.store.relatedRoute(it.id)) },
        onCardLongClick = if (menus) ({ intents.openRelatedMenu(it.id) }) else null,
        onViewAll = intents.store.relatedHubRoute(hub.id)?.let { route -> { intents.navigate(route) } },
    )
}

/**
 * Wide windows: the backdrop behind the whole screen, near-black under the details and clearing past them, fading to
 * the page at the bottom. The details in a column on the left: the title, the metadata line, the ratings, the actions,
 * the track status, the overview, then the cast, the extras, the related hubs and the information; a show's season
 * chips and episode rows in a column on the right (at the window's end, as [wideColumns] sizes it), the backdrop
 * dimmed under them. A movie's column runs to the window's end; a show's takes what the episodes leave, so nothing
 * but the gap lies between the two. The text stays at most [InfoMaxWidth] wide while the rows fill the column, and the
 * backdrop clears past the text. A movie's details start lower, under the backdrop's picture. Until the action row's
 * buttons are known ([MediaDetailUiState.actionsReady]) only the backdrop and the title show; a show's episodes come
 * in once its first episode list has, whole.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WidePage(state: MediaDetailUiState, hero: DetailHeroUi, focus: FocusMemory, intents: DetailIntents, width: Dp, height: Dp) {
    val dimens = LocalPlezyDimens.current
    val reach = dimens.focusReach
    val series = state.episodes != null
    val usable = width - dimens.screenPadding * 2
    val columns = wideColumns(usable, series)
    val textWidth = columns.text
    val top = BackButtonSpace
    val detailsTop = if (series) top else (height * 0.3f).coerceAtLeast(top)
    val box = DpSize(textWidth, WideLogoHeight)
    val platformScroll = LocalBringIntoViewSpec.current
    val stayInView = remember(platformScroll) { StayInViewSpec(platformScroll) }
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        WideBackdrop(hero, navigationInset + dimens.screenPadding + if (series) columns.details else textWidth, softEdge = (width * 0.25f).coerceIn(200.dp, 400.dp), dim = series, Modifier.fillMaxSize())
        CompositionLocalProvider(LocalBringIntoViewSpec provides stayInView) {
            Column(
                Modifier
                    .padding(start = dimens.screenPadding - reach)
                    .width(columns.details + reach * 2)
                    .fillMaxHeight()
                    .verticalScroll(scroll)
                    .padding(horizontal = reach)
                    .padding(top = detailsTop, bottom = dimens.sectionSpacing * 2),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Headline(state, hero, focus, intents, centred = false, box, scrollToTop = { scroll.animateScrollTo(0) }, textWidth = textWidth)
                if (state.actionsReady) {
                    CompositionLocalProvider(LocalPlezyDimens provides dimens.copy(screenPadding = reach)) {
                        CastShelf(state.cast, focus, intents, Modifier.bleed(reach))
                        ExtrasShelf(state.extras, focus, intents, Modifier.bleed(reach))
                        for (hub in state.related) RelatedHub(hub, state.actions.more, focus, intents, Modifier.bleed(reach))
                    }
                    Information(state.info, Modifier.widthIn(max = textWidth), focus = focus, personRoute = intents.store::personRoute)
                }
            }
        }
        // Under the back button, once the details' column has left its top: across the page, as on every screen, so the
        // backdrop under the column shows no edge of it (a show's episodes are drawn over it).
        ScrollEdgeScrim({ scroll.canScrollBackward }, BackButtonSpace)
        if (series && state.actionsReady && !state.episodesPending) {
            EpisodesPane(
                state,
                focus,
                intents,
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = dimens.screenPadding - RowInset, top = 16.dp)
                    .width(columns.episodes + RowInset * 2)
                    .fillMaxHeight(),
                largeRows = columns.largeRows,
            )
        }
    }
}

/**
 * Lays the content out [by] wider on both sides: a shelf's cards scroll out of sight past the column's edges; a pressable
 * text's inset falls outside the column, its words in line with the column's other text.
 */
internal fun Modifier.bleed(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx() * 2
    val placeable = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + extra, minWidth = constraints.minWidth + extra))
    layout(placeable.width - extra, placeable.height) { placeable.placeRelative(-extra / 2, 0) }
}

/**
 * A show's episodes beside its details (wide windows): the season chips over the selected season's rows, paged as the
 * list's end comes into view. A deep link's episode is scrolled to the middle and focused once. With [largeRows] (a
 * column past its usual width) each row has a 264 dp thumbnail (else 176 dp) and up to three lines of overview.
 */
@Composable
private fun EpisodesPane(state: MediaDetailUiState, focus: FocusMemory, intents: DetailIntents, modifier: Modifier, largeRows: Boolean) {
    val dimens = LocalPlezyDimens.current
    val list = rememberSaveable(state.selectedSeason, saver = LazyListState.Saver) { LazyListState() }
    val episodes = state.episodes ?: return
    InitialDetailFocus(state, list, focus, firstRow = 0)
    Column(modifier) {
        if (state.seasons.isNotEmpty()) {
            SeasonChips(state, focus, intents.store::selectSeason, intents.openSeasonMenu, inset = RowInset, Modifier.padding(bottom = 4.dp))
        } else {
            SectionTitle(T.libraries.groupings.episodes, Modifier.padding(horizontal = RowInset).padding(bottom = dimens.shelfHeaderGap))
        }
        LazyColumn(
            Modifier.fillMaxSize().layoutProbe("detail.episodes", reportsFocus = false),
            state = list,
            contentPadding = PaddingValues(bottom = dimens.sectionSpacing * 2),
        ) {
            if (episodes.load == SectionLoad.CONTENT) {
                items(episodes.rows, key = { "ep:${it.id}" }) { row ->
                    EpisodeRow(row, focus, intents, thumbnailWidth = if (largeRows) 264.dp else 176.dp, overviewLines = if (largeRows) 3 else 2)
                }
                item(key = "episodes.tail") { EpisodesTail(state, intents) }
            } else {
                item(key = "episodes.state") { EpisodesState(state, intents) }
            }
        }
    }
}

/**
 * The title, the metadata line and the ratings row, the actions, the track status and the overview, centred
 * ([centred], narrow windows) or from the start; the overview across the column, the title, the metadata line, the
 * track status and the overview at most [textWidth] wide (the actions' row across the whole column). The title fills
 * [titleBox] ([titleModifier] on it). A move Up onto the actions with the keyboard or a D-pad brings the page back to
 * its top ([scrollToTop]). Until the action row's buttons are known ([MediaDetailUiState.actionsReady]) the title shows
 * alone: what follows it comes in together then, so nothing moves the page or re-centres the row.
 */
@Composable
private fun Headline(
    state: MediaDetailUiState,
    hero: DetailHeroUi,
    focus: FocusMemory,
    intents: DetailIntents,
    centred: Boolean,
    titleBox: DpSize,
    scrollToTop: suspend () -> Unit,
    titleModifier: Modifier = Modifier,
    textWidth: Dp = Dp.Unspecified,
    slot: Dp? = null,
    nameModifier: Modifier = Modifier,
    onLogo: (Boolean) -> Unit = {},
) {
    val alignment = if (centred) Alignment.CenterHorizontally else Alignment.Start
    val scope = rememberCoroutineScope()
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    // Play's own requester, which the overview's Up goes to.
    val play = remember { FocusRequester() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HeadlineGap), horizontalAlignment = alignment) {
        TitleArt(hero, centred, titleBox, titleModifier.widthIn(max = textWidth), slot, nameModifier, onLogo)
        if (!state.actionsReady) return@Column
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = alignment) {
            MetaLine(hero, centred, Modifier.widthIn(max = textWidth))
            RatingsRow(hero, centred)
        }
        DetailActions(
            state,
            focus,
            play,
            intents,
            Modifier.onFocusChanged { if (it.hasFocus && keyboard) scope.launch { scrollToTop() } },
        )
        if (state.tracks != null || state.tracksLoading) {
            TrackStatus(
                state.tracks,
                TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp, lineHeight = 1.2.em, color = PlezyColors.TextMuted),
                if (centred) Modifier else Modifier.widthIn(max = textWidth).fillMaxWidth(),
            )
        }
        hero.summary?.let { Overview(it, hero.title, focus, up = play, Modifier.widthIn(max = textWidth)) }
        state.loadError?.let { DetailsFailed(it, intents.store::retry, centred, Modifier.widthIn(max = textWidth)) }
    }
}

/**
 * The one row of actions ([ActionRow]), never wrapping: Play (with its label) and the version picker, the cast button
 * (on phones it sits across from Back instead: [castInTopBar]), then round buttons over the picture for the trailer,
 * Shuffle, the download, the watched mark and the watchlist, then ⋮ (the item's media menu, online, without the entries
 * of the buttons the row shows). Where the row has no room for them all (a phone, the details' column beside a show's
 * episodes) the watched mark stays longest, then Shuffle, then the download, the others shed first ([fitActions]), each
 * back in ⋮'s menu. Narrow windows: the row is one compact group, which the headline centres. Harness name
 * `detail.actions`.
 */
@Composable
private fun DetailActions(state: MediaDetailUiState, focus: FocusMemory, play: FocusRequester, intents: DetailIntents, modifier: Modifier) {
    val offered = offeredActions(state, intents)
    val actions = state.actions
    ActionRow(
        "detail.actions",
        modifier,
        shed = { slots ->
            val shown = fitActions(offered, slots, actions.more)
            for (action in shown) key(action) { ActionButton(action, state, intents, Modifier.rememberFocus(focus, "action/$action")) }
            if (actions.more) MoreButton(intents, actions.onRow(shown), Modifier.rememberFocus(focus, "more"))
        },
    ) {
        PlaySplitButton(actions, intents.store, focus, play)
        if (!castInTopBar) CastButton(Modifier.rememberFocus(focus, "cast"), IconButtonStyle.TONAL)
    }
}

/**
 * The narrow page's backdrop across the top, turning through the hero's backgrounds ([CyclingBackdrop]; the poster
 * where there is none), dimmed towards the page's colour under the status bar and behind the title, from [titleTop] to
 * [titleFoot] ([heroScrimStops]; [logo]: a logo shows there). Beside a rail it runs under it. Harness name `detail.backdrop`.
 */
@Composable
private fun NarrowBackdrop(hero: DetailHeroUi, logo: Boolean, titleTop: Dp, titleFoot: Dp, modifier: Modifier) {
    val page = PlezyColors.Background
    val statusBar = statusBarOverlap
    NavigationBackdrop(modifier.layoutProbe("detail.backdrop", reportsFocus = false)) {
        CyclingBackdrop(hero.title, hero.backdrops, Modifier.matchParentSize(), fallback = hero.poster)
        Box(
            Modifier.matchParentSize().drawWithCache {
                val brush = Brush.verticalGradient(*heroScrimStops(page, size.height, statusBar.toPx(), titleTop.toPx(), titleFoot.toPx(), logo))
                onDrawBehind { drawRect(brush) }
            },
        )
    }
}

/**
 * Wide windows: the backdrop behind the whole page, turning through the hero's backgrounds ([CyclingBackdrop]; the
 * poster where there is none). From the leading edge the picture stays near-black as far as the details' column
 * reaches ([infoEnd]), so every line of it reads, then clears over [softEdge]; the bottom fades to the page too. [dim]
 * darkens the rest of the picture (under a show's episodes).
 */
@Composable
private fun WideBackdrop(hero: DetailHeroUi, infoEnd: Dp, softEdge: Dp, dim: Boolean, modifier: Modifier) {
    val page = PlezyColors.Background
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    NavigationBackdrop(modifier.layoutProbe("detail.backdrop", reportsFocus = false)) {
        CyclingBackdrop(hero.title, hero.backdrops, Modifier.matchParentSize(), fallback = hero.poster)
        Box(
            Modifier.matchParentSize().drawWithCache {
                val end = (infoEnd + softEdge).toPx()
                val solid = infoEnd / (infoEnd + softEdge)
                val dimAlpha = if (dim) SERIES_DIM else 0f
                val stops = (fadeStops(page, 0f, solid, from = 0.96f, to = COLUMN_SCRIM) + fadeStops(page, solid, 1f, from = COLUMN_SCRIM))
                    .map { (at, color) -> at to color.copy(alpha = 1 - (1 - color.alpha) * (1 - dimAlpha)) }
                    .toTypedArray()
                val across = if (rtl) Brush.horizontalGradient(*stops, startX = size.width, endX = size.width - end) else Brush.horizontalGradient(*stops, startX = 0f, endX = end)
                val acrossWidth = if (dim) size.width else minOf(end, size.width)
                val acrossLeft = if (rtl) size.width - acrossWidth else 0f
                val bottomTop = size.height * 0.45f
                val bottom = Brush.verticalGradient(*fadeStops(page, 0.45f, 1f, from = 0f, to = 1f), startY = 0f, endY = size.height)
                onDrawBehind {
                    drawRect(across, topLeft = Offset(acrossLeft, 0f), size = Size(acrossWidth, size.height))
                    drawRect(bottom, topLeft = Offset(0f, bottomTop), size = Size(size.width, size.height - bottomTop))
                }
            },
        )
    }
}

/** How dark a show's backdrop is under its episodes, so the season names over it read. */
private const val SERIES_DIM = 0.7f

/** How dark the wide backdrop stays at the details' column's far edge, where its scrim starts to clear. */
private const val COLUMN_SCRIM = 0.86f

/**
 * Once per screen, a deep link's first focus ([MediaDetailUiState.initialFocus]): scrolls [list] to its episode row
 * ([firstRow] the list's index of the first row) or the season chips and centres it, then focuses the row or the
 * selected season's chip.
 */
@Composable
private fun InitialDetailFocus(state: MediaDetailUiState, list: LazyListState, focus: FocusMemory, firstRow: Int) {
    var applied by rememberSaveable { mutableStateOf(false) }
    // The page shows its rows only once its actions and episodes are in: nothing to scroll to or focus before.
    val target = state.initialFocus.takeIf { state.actionsReady && !state.episodesPending }
    LaunchedEffect(target) {
        if (target == null || applied) return@LaunchedEffect
        applied = true
        val episodeId = target.episodeId
        val (index, key) = if (episodeId != null) {
            firstRow + state.episodes!!.rows.indexOfFirst { it.id == episodeId } to episodeFocusKey(episodeId)
        } else {
            (firstRow - 1).coerceAtLeast(0) to seasonFocusKey(state.seasons[target.seasonIndex!!].id)
        }
        list.scrollToItem(index.coerceAtLeast(0))
        list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.let { item ->
            list.scrollBy(item.offset + item.size / 2f - (list.layoutInfo.viewportEndOffset + list.layoutInfo.viewportStartOffset) / 2f)
        }
        repeat(INITIAL_FOCUS_FRAMES) {
            withFrameNanos { }
            if (focus.place(key)) return@LaunchedEffect
        }
    }
}

/** How many frames the initial focus waits for its row to attach after the scroll. */
private const val INITIAL_FOCUS_FRAMES = 30
