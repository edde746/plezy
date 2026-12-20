package com.edde746.plezy.ui.detail

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import com.edde746.plezy.ui.focus.StaysPut
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import com.edde746.plezy.ui.components.ScrollRow
import com.edde746.plezy.ui.components.rowCardWidth
import com.edde746.plezy.presentation.layout.CardShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import com.edde746.plezy.ui.image.effectMillis
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.detail.DetailHeroUi
import com.edde746.plezy.presentation.detail.EpisodeRowUi
import com.edde746.plezy.presentation.detail.MediaDetailUiState
import com.edde746.plezy.presentation.detail.SectionLoad
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.components.ActionRow
import com.edde746.plezy.ui.components.CornerSpotlightBackdrop
import com.edde746.plezy.ui.components.SectionTitle
import com.edde746.plezy.ui.components.menuGestures
import dev.edde746.focus.FocusMemory
import com.edde746.plezy.ui.focus.focusReach
import dev.edde746.focus.focusRing
import dev.edde746.focus.isFocusVisible
import dev.edde746.focus.rememberFocus
import com.edde746.plezy.ui.focus.tvRow
import com.edde746.plezy.ui.navigation.NavigationBackdrop
import com.edde746.plezy.ui.navigation.clipToNavigation
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.edde746.plezy.presentation.detail.CastUi
import com.edde746.plezy.ui.components.PlezySurface
import com.edde746.plezy.ui.components.ShelfRow
import com.edde746.plezy.ui.theme.contentDirection

/**
 * The TV detail: one page of sections over the item's corner spotlight backdrop ([TvBackdrop]), top to bottom:
 * for movies and standalone episodes, the title block (the logo, the metadata line, the ratings with the user's rating
 * at their end, two lines of overview ending in More); for shows and seasons, the persistent episodic hero
 * ([TvEpisodicHero]: the show logo over the highlighted episode's localized code, title, metadata, and 3-line summary,
 * with show metadata/ratings/summary fallbacks when no episode is shown); then the action row ([TvActionRow]: Play, the
 * versions, every offered button and ⋮; nothing shed), the track status, a show's season chips ([SeasonChips]: focus
 * selects the season, each chip's menu is the season's media menu: watched, download, delete), the selected season's
 * episode row ([TvEpisodes]), then Extras, the related hubs (each with View all where it has more), Cast, and the
 * information. Highlighting an episode previews it in the hero and track status
 * ([MediaDetailStore.previewEpisode][com.edde746.plezy.presentation.detail.MediaDetailStore.previewEpisode])
 * without changing the show's Play target or `showPlay` contract, while activating an episode card plays that episode
 * directly. Hero, actions, seasons, and episodes remain together at [HERO_STOP]; scrolling into Extras, related hubs,
 * Cast, or Info moves the focused section under [SmallTitle], fading out the hero band and dimming the backdrop. The
 * title block shows as soon as the item does (the card's while the server's loads); the action row and sections below
 * are composed as their data lands, the row shown whole once its buttons are known ([tvActionsShown]), the sections
 * once the page is [MediaDetailUiState.ready] ([Held]); focus starts on [tvFocusStart].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvDetailPage(state: MediaDetailUiState, hero: DetailHeroUi, focus: FocusMemory, intents: DetailIntents) {
    val dimens = LocalPlezyDimens.current
    val store = intents.store
    val isEpisodic = state.kind == MediaKind.SHOW || state.kind == MediaKind.SEASON
    val textMuted = PlezyColors.TextMuted
    val trackStyle = remember(isEpisodic, textMuted) {
        TextStyle(
            fontSize = if (isEpisodic) 14.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.1.sp,
            lineHeight = 1.2.em,
            color = textMuted,
        )
    }

    // Track the active episode synchronously for TV shows and seasons so the top hero banner stays visible,
    // immediately reflects the active season's episode, and clears stale state when switching to an empty/loading season.
    val episodeRows = state.episodes?.rows.orEmpty()
    val startEpisodeId = episodeRows.firstOrNull { it.id == state.initialEpisodeId }?.id ?: episodeRows.firstOrNull()?.id
    var shownEpisodeId by rememberSaveable(state.selectedSeason) { mutableStateOf(startEpisodeId) }
    val shownEpisode = episodeRows.firstOrNull { it.id == shownEpisodeId }
        ?: episodeRows.firstOrNull { it.id == state.initialEpisodeId }
        ?: episodeRows.firstOrNull()
    LaunchedEffect(isEpisodic, shownEpisode?.id) {
        if (isEpisodic) {
            store.previewEpisode(shownEpisode?.id)
        }
    }

    // For shows/seasons, Hero + Actions + Seasons + Episodes live together at HERO_STOP so the hero
    // banner never disappears and episodes stay comfortably visible without getting pushed off-screen.
    // Scrolling down into Extras / Related / Cast / Info transitions to those lower stops.
    var stop by rememberSaveable { mutableStateOf(HERO_STOP) }
    val dim by animateFloatAsState(if (stop == HERO_STOP) 0f else 1f, tween(PAGE_MOVE_MS))
    // The section below the screen (half a screen ahead) is composed and measured while the page rests, not in the frame
    // its move starts: composing a hub of cards there held that frame back most of a second on a TV box, the move then
    // drawn as two jumps. The one moved off above stays composed for the way back.
    val list = rememberLazyListState(remember { LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.5f) })
    // The page's sections in the list's order, so a stop is the list's index of its section.
    val sections = buildList {
        add(HERO_STOP)
        add("actions")
        if (state.seasons.isNotEmpty()) add("seasons")
        if (state.episodes != null) add("episodes")
        if (state.extras.isNotEmpty()) add("extras")
        state.related.forEach { add("hub:${it.id}") }
        if (state.cast.isNotEmpty()) add("cast")
        if (state.info.isNotEmpty()) add("info")
    }
    fun indexOfStop(key: String) = sections.indexOf(key)
    // Focus moving into a section moves the page there.
    fun Modifier.stopAt(key: String) = onFocusChanged { if (it.hasFocus) stop = key }
    // Focus doesn't scroll the page itself (the stops do); the rows inside its sections scroll as the platform's do.
    val platformScroll = LocalBringIntoViewSpec.current
    val section: @Composable (@Composable () -> Unit) -> Unit = { content -> CompositionLocalProvider(LocalBringIntoViewSpec provides platformScroll, content = content) }
    // The sections show whole once they have all landed (no section moves in after it), laid out meanwhile from the
    // page's second frame on: the first, the title block's, waits for none of it.
    val held: @Composable (@Composable () -> Unit) -> Unit = { content -> section { Held(state.ready, content) } }
    var laidOut by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        laidOut = true
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = dimens.screenPadding
        val top = if (isEpisodic) EpisodicTopPadding else maxHeight * TOP_SHARE
        val belowTop = maxOf(dimens.sectionSpacing, SmallTitleSpace - top)
        val restsAt = with(LocalDensity.current) { (top - (SmallTitleSpace - belowTop)).roundToPx() }.coerceAtLeast(0)
        LaunchedEffect(stop, state.ready) {
            if (!state.ready) return@LaunchedEffect
            val index = indexOfStop(stop)
            if (index <= 0) list.animateScrollToItem(0) else list.animateScrollToItem(index, restsAt)
        }
        NavigationBackdrop(Modifier.fillMaxSize()) { TvBackdrop(hero) { dim } }
        CompositionLocalProvider(LocalBringIntoViewSpec provides StaysPut) {
            LazyColumn(
                Modifier.fillMaxSize().layoutProbe("detail.page", reportsFocus = false),
                state = list,
                // Room below the last section for it to rest at the top as well: a list ending short of that stops
                // with the section above it under the title's line.
                contentPadding = PaddingValues(top = top, bottom = maxHeight - SmallTitleSpace),
            ) {
                item(key = "hero") {
                    section {
                        if (isEpisodic) {
                            TvEpisodicHero(
                                state = state,
                                hero = hero,
                                episode = shownEpisode,
                                modifier = Modifier
                                    .padding(horizontal = side)
                                    .widthIn(max = EpisodicHeroWidth)
                                    .graphicsLayer { alpha = 1f - dim }
                                    .layoutProbe("detail.info", reportsFocus = false),
                            )
                        } else {
                            Column(
                                Modifier
                                    .padding(horizontal = side)
                                    .widthIn(max = TextColumnWidth)
                                    .graphicsLayer { alpha = 1f - dim }
                                    .stopAt(HERO_STOP)
                                    .layoutProbe("detail.info", reportsFocus = false),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TitleArt(hero, centred = false, LogoBox)
                                MetaLine(hero, centred = false, maxLines = 1)
                                RatingsRow(hero, centred = false, tv = true)
                                hero.summary?.let { Overview(it, hero.title, focus, up = null, lines = 2) }
                            }
                        }
                    }
                }
                if (!state.ready && !laidOut) return@LazyColumn
                item(key = "actions") {
                    // Shown as its buttons are known, ahead of the sections: nothing in the row comes in later.
                    section {
                        Held(tvActionsShown(state)) {
                            Column(
                                Modifier
                                    .padding(horizontal = side)
                                    .padding(top = if (isEpisodic) 10.dp else 12.dp)
                                    .graphicsLayer { alpha = 1f - dim }
                                    .stopAt(HERO_STOP),
                            ) {
                                if (isEpisodic) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TvActionRow(state, focus, intents)
                                        if (state.tracks != null || state.tracksLoading) {
                                            TrackStatus(
                                                state.tracks,
                                                trackStyle,
                                                Modifier.weight(1f, fill = false),
                                            )
                                        }
                                    }
                                } else {
                                    TvActionRow(state, focus, intents)
                                    if (state.tracks != null || state.tracksLoading) {
                                        TrackStatus(
                                            state.tracks,
                                            trackStyle,
                                            Modifier.padding(top = 6.dp).widthIn(max = TextColumnWidth),
                                        )
                                    }
                                }
                                state.loadError?.let { DetailsFailed(it, store::retry, centred = false, Modifier.padding(top = 14.dp).widthIn(max = TextColumnWidth)) }
                            }
                        }
                    }
                }
                if (state.seasons.isNotEmpty()) {
                    item(key = "seasons") {
                        held {
                            SeasonChips(
                                state,
                                focus,
                                store::selectSeason,
                                intents.openSeasonMenu,
                                inset = side,
                                modifier = Modifier
                                    .padding(top = 10.dp)
                                    .graphicsLayer { alpha = 1f - dim }
                                    .stopAt(HERO_STOP),
                                up = { focus.focus(PLAY_KEY) },
                            )
                        }
                    }
                }
                if (state.episodes != null) {
                    item(key = "episodes") {
                        held {
                            TvEpisodes(
                                state = state,
                                focus = focus,
                                intents = intents,
                                shownId = shownEpisode?.id,
                                onEpisodeFocused = { id ->
                                    shownEpisodeId = id
                                    intents.store.previewEpisode(id)
                                },
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .graphicsLayer { alpha = 1f - dim }
                                    .stopAt(HERO_STOP),
                            )
                        }
                    }
                }
                val below = Modifier.padding(top = belowTop)
                if (state.extras.isNotEmpty()) item(key = "extras") { held { ExtrasShelf(state.extras, focus, intents, below.stopAt("extras")) } }
                items(state.related, key = { "hub:${it.id}" }) { hub -> held { RelatedHub(hub, state.actions.more, focus, intents, below.stopAt("hub:${hub.id}")) } }
                // The viewing choices first; the cast after them, as names.
                if (state.cast.isNotEmpty()) item(key = "cast") { held { TvCastRow(state.cast, focus, intents, below.stopAt("cast")) } }
                if (state.info.isNotEmpty()) {
                    item(key = "info") { held { Information(state.info, Modifier.padding(horizontal = side).then(below).stopAt("info")) } }
                }
            }
        }
        SmallTitle(hero.title, side) { dim }
    }
}

/**
 * Persistent episode hero for TV shows and seasons: show ClearLogo (or title) on top, followed by the
 * currently highlighted episode's localized code, title, technical and air metadata, and a fixed-height
 * 3-line episode description (falling back to show metadata, ratings, and spoiler-safe summary when no
 * episode is loaded or an episode lacks its own synopsis).
 */
@Composable
private fun TvEpisodicHero(
    state: MediaDetailUiState,
    hero: DetailHeroUi,
    episode: EpisodeRowUi?,
    modifier: Modifier = Modifier,
) {
    val accent = PlezyColors.Primary
    val textColor = PlezyColors.Text
    val mutedText = PlezyColors.TextMuted
    val metadataColor = remember(textColor) { textColor.copy(alpha = 0.82f) }
    val summaryColor = remember(textColor) { textColor.copy(alpha = 0.80f) }
    val typography = MaterialTheme.typography
    val direction = LocalLayoutDirection.current
    val codeStyle = remember(typography, direction) {
        typography.titleMedium.copy(fontWeight = FontWeight.Bold).contentDirection(direction)
    }
    val episodeTitleStyle = remember(typography, direction) {
        typography.titleMedium.copy(fontWeight = FontWeight.SemiBold).contentDirection(direction)
    }
    val metadataStyle = remember(typography, direction) {
        typography.bodyMedium.contentDirection(direction)
    }
    val summaryStyle = remember(typography, direction) {
        typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 20.sp).contentDirection(direction)
    }
    val fadeInMs = effectMillis(150)
    val fadeOutMs = effectMillis(110)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TitleArt(hero, centred = false, EpisodicLogoBox, showEpisodeTitle = false)
        AnimatedContent(
            targetState = episode,
            transitionSpec = { fadeIn(tween(fadeInMs)) togetherWith fadeOut(tween(fadeOutMs)) },
            contentKey = { it?.id },
            label = "tvEpisodeHero",
        ) { ep ->
            if (ep == null) {
                val episodesLoad = state.episodes?.load
                Column(
                    Modifier.heightIn(min = EpisodicInfoHeight).layoutProbe("detail.episodeDetails", reportsFocus = false),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MetaLine(hero, centred = false, maxLines = 1)
                    RatingsRow(hero, centred = false, tv = true)
                    if (episodesLoad == null || episodesLoad == SectionLoad.EMPTY || episodesLoad == SectionLoad.ERROR) {
                        hero.summary?.let { summary ->
                            Text(
                                summary,
                                style = summaryStyle,
                                color = summaryColor,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                return@AnimatedContent
            }
            val cleanTitle = remember(ep.title, ep.number) {
                ep.number?.let { num ->
                    ep.title.removePrefix("$num. ").ifBlank { ep.title }
                } ?: ep.title
            }
            val metadataText = remember(ep.metadata) { ep.metadata.joinToString("  •  ") }
            val summaryText = ep.summary ?: hero.summary?.takeIf { !ep.blurThumb }
            Column(
                Modifier.heightIn(min = EpisodicInfoHeight).layoutProbe("detail.episodeDetails", reportsFocus = false),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ep.code?.let { code ->
                        Text(
                            code,
                            style = codeStyle,
                            color = accent,
                            maxLines = 1,
                        )
                        Text(
                            "·",
                            style = typography.titleMedium,
                            color = mutedText,
                            maxLines = 1,
                        )
                    }
                    Text(
                        cleanTitle,
                        style = episodeTitleStyle,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (metadataText.isNotEmpty() || ep.download != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ep.download?.let { EpisodeDownloadMark(it) }
                        if (metadataText.isNotEmpty()) {
                            Text(
                                metadataText,
                                style = metadataStyle,
                                color = metadataColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    summaryText.orEmpty(),
                    style = summaryStyle,
                    color = summaryColor,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * [content] composed and measured (its images asked for) at its size, but placed only once [shown]: unplaced, it is
 * neither drawn nor focused, and it is kept from screen readers; showing it takes a placement, not a frame of
 * composition.
 */
@Composable
private fun Held(shown: Boolean, content: @Composable () -> Unit) {
    Layout(content, if (shown) Modifier else Modifier.clearAndSetSemantics {}) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints) }
        layout(placeables.maxOfOrNull { it.width } ?: 0, placeables.maxOfOrNull { it.height } ?: 0) {
            if (shown) placeables.forEach { it.place(0, 0) }
        }
    }
}

/**
 * The title's name on one line at the top of the page, faded in by [shown] (0-1) as the page moves off the title block,
 * over a fade from the page's background so the section under it reads. Harness name `detail.smallTitle`.
 */
@Composable
private fun SmallTitle(title: String, side: Dp, shown: () -> Float) {
    val page = PlezyColors.Background
    val typography = MaterialTheme.typography
    val titleStyle = remember(typography) { typography.titleMedium.copy(fontWeight = FontWeight.SemiBold) }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = SmallTitleSpace)
            .graphicsLayer { alpha = shown() }
            .background(Brush.verticalGradient(0.6f to page, 1f to page.copy(alpha = 0f)))
            .layoutProbe("detail.smallTitle", reportsFocus = false),
    ) {
        Text(
            title,
            Modifier.padding(start = side, end = side, top = SmallTitleTop).widthIn(max = TextColumnWidth),
            style = titleStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The page's stop on the hero, action row, seasons, and episodes. */
private const val HERO_STOP = "hero"

/** Room at the top for the title's name once the page has moved off the title block, clear of TV overscan. */
private val SmallTitleSpace = 56.dp
private val SmallTitleTop = 20.dp

/** How long the backdrop takes to dim. */
private const val PAGE_MOVE_MS = 240

/** The title block starts this far down the screen on movies/standalone items. */
private const val TOP_SHARE = 0.05f

/** Compact top margin for the unified TV show episode hero layout. */
private val EpisodicTopPadding = 20.dp

/** Fixed height of the highlighted episode's title + metadata + 3-line summary so rows below stay steady. */
private val EpisodicInfoHeight = 112.dp

/** Maximum text column width for the TV show episode hero (keeps trailing corner fanart uncluttered). */
private val EpisodicHeroWidth = 540.dp

/** The title block's text column is at most this wide. */
private val TextColumnWidth = 720.dp

/** The logo's largest size on movies. */
private val LogoBox = DpSize(300.dp, 72.dp)

/** The show ClearLogo size in the persistent TV episode hero layout. */
private val EpisodicLogoBox = DpSize(280.dp, 64.dp)

/**
 * The action row across the page ([ActionRow]): Play (with its label), the versions, then every offered round button
 * ([offeredActions]: the trailer, Shuffle, the download, the watched mark, the watchlist) and ⋮, whose menu leaves
 * those out; on TV nothing is shed. Left and Right move along it; a move into it lands on the button
 * that had focus last, else Play. Harness name `detail.actions`.
 */
@Composable
private fun TvActionRow(state: MediaDetailUiState, focus: FocusMemory, intents: DetailIntents) {
    val actions = state.actions
    val offered = offeredActions(state, intents)
    ActionRow("detail.actions", Modifier.tvRow { focus.focus(PLAY_KEY) }) {
        PlaySplitButton(actions, intents.store, focus)
        for (action in offered) {
            ActionButton(action, state, intents, Modifier.rememberFocus(focus, "action/${action.name}"))
        }
        if (actions.more) MoreButton(intents, actions.onRow(offered), Modifier.rememberFocus(focus, "more"))
    }
}

/**
 * The selected season's episodes as a horizontal row of 16:9 cards ([TvEpisodeCard]), paged as its end
 * comes into view. Episode details live persistently in the top hero banner ([TvEpisodicHero]), so the
 * episode strip sits right below the season bar without extra text pushing it toward the bottom.
 */
@Composable
private fun TvEpisodes(
    state: MediaDetailUiState,
    focus: FocusMemory,
    intents: DetailIntents,
    shownId: String?,
    onEpisodeFocused: (String) -> Unit,
    modifier: Modifier,
) {
    val episodes = state.episodes ?: return
    val side = LocalPlezyDimens.current.screenPadding
    if (episodes.load != SectionLoad.CONTENT) {
        Column(modifier.fillMaxWidth().heightIn(min = 136.dp)) {
            if (state.seasons.isEmpty()) SectionTitle(T.libraries.groupings.episodes, Modifier.padding(horizontal = side))
            EpisodesState(state, intents)
        }
        return
    }
    val rows = episodes.rows
    val startId = rows.firstOrNull { it.id == state.initialEpisodeId }?.id ?: rows.firstOrNull()?.id
    val row = rememberSaveable(state.selectedSeason, saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
        androidx.compose.foundation.lazy.LazyListState((rows.indexOfFirst { it.id == startId } - 1).coerceAtLeast(0))
    }
    Column(modifier.fillMaxWidth()) {
        if (state.seasons.isEmpty()) SectionTitle(T.libraries.groupings.episodes, Modifier.padding(horizontal = side).padding(bottom = LocalPlezyDimens.current.shelfHeaderGap))
        ScrollRow(
            Modifier
                .fillMaxWidth()
                .clipToNavigation()
                .tvRow(
                    up = {
                        focus.focus(state.seasons.getOrNull(state.selectedSeason)?.let { seasonFocusKey(it.id) } ?: PLAY_KEY)
                    },
                ) { (shownId ?: startId)?.let { focus.focus(episodeFocusKey(it)) } }
                .layoutProbe("detail.episodes", reportsFocus = false),
            state = row,
            contentPadding = PaddingValues(horizontal = side, vertical = LocalPlezyDimens.current.focusReach),
            horizontalArrangement = Arrangement.spacedBy(EpisodeGap),
        ) {
            itemsIndexed(rows, key = { _, it -> it.id }) { _, episode ->
                TvEpisodeCard(episode, focus, intents) { onEpisodeFocused(episode.id) }
            }
            if (episodes.moreFailed || episodes.hasMore) {
                item(key = "tail") { EpisodesTail(state, intents, Modifier.width(rowCardWidth(CardShape.WIDE))) }
            }
        }
    }
}

private val EpisodeGap = 10.dp

/**
 * An episode's 16:9 card ([EpisodeThumbnail]: progress, a check once watched, blurred while a spoiler)
 * with a clean 1-line title caption underneath. Select plays it (directly, whatever the card preference);
 * a held Select, a right click or the Menu key opens its media menu, offline too.
 * Harness name `detail.episode.<id>`.
 */
@Composable
private fun TvEpisodeCard(episode: EpisodeRowUi, focus: FocusMemory, intents: DetailIntents, onFocused: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val showFocus = focused && isFocusVisible()
    val openMenu = { intents.openEpisodeMenu(episode.id) }
    val typography = MaterialTheme.typography
    val direction = LocalLayoutDirection.current
    val titleStyle = remember(typography, direction, showFocus) {
        typography.labelMedium.copy(
            fontWeight = if (showFocus) FontWeight.SemiBold else FontWeight.Normal,
        ).contentDirection(direction)
    }
    Column(
        Modifier
            .width(rowCardWidth(CardShape.WIDE))
            .zIndex(if (showFocus) 1f else 0f)
            .rememberFocus(focus, episodeFocusKey(episode.id))
            .onFocusChanged { if (it.isFocused) onFocused() }
            .menuGestures(openMenu)
            .semantics(mergeDescendants = true) { contentDescription = episode.title }
            .combinedClickable(interactions, indication = null, onLongClick = openMenu) { intents.store.playEpisode(episode.id) }
            .layoutProbe("detail.episode.${episode.id}"),
    ) {
        EpisodeThumbnail(
            episode.thumb,
            episode.blurThumb,
            Modifier.fillMaxWidth().focusRing(ThumbnailShape, showFocus),
            watched = episode.watched,
            progress = episode.progress?.toFloat(),
        )
        Text(
            episode.title,
            Modifier.padding(top = 8.dp),
            style = titleStyle,
            color = if (showFocus) PlezyColors.Text else PlezyColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The TV page's action row shows (and focus starts): a movie's or an episode's as soon as its buttons are known
 * ([MediaDetailUiState.actionsReady]); a show's, whose focus starts in the episode strip right below the action row
 * and season chips, waits for [MediaDetailUiState.ready] so focus lands directly on the initial episode rather than
 * flashing on Play first.
 */
internal fun tvActionsShown(state: MediaDetailUiState): Boolean = if (state.episodes == null) state.actionsReady else state.ready

/**
 * The key of the element the TV detail focuses first ([RestoreFocus]'s fallback): Play on a movie; on a show or season
 * the selected season's episode the route names, else the on-deck one ([MediaDetailUiState.initialEpisodeId]), else
 * its first; Play otherwise.
 */
internal fun tvFocusStart(state: MediaDetailUiState): String {
    if (state.kind == MediaKind.MOVIE) return PLAY_KEY
    val episodes = state.episodes ?: return PLAY_KEY
    val rows = if (episodes.load == SectionLoad.CONTENT) episodes.rows else return PLAY_KEY
    val row = rows.firstOrNull { it.id == state.initialEpisodeId } ?: rows.firstOrNull() ?: return PLAY_KEY
    return episodeFocusKey(row.id)
}

/**
 * Corner-feathered top-trailing spotlight backdrop behind the TV detail page ([CornerSpotlightBackdrop];
 * the poster where there is none), keeping the leading title and episode summary on a calm surface while
 * preserving top-trailing fanart. [dim] (0 to 1) gently dims it once focus scrolls below episodes into
 * Extras, Related, Cast, or Info. Harness name `detail.backdrop`.
 */
@Composable
private fun TvBackdrop(hero: DetailHeroUi, dim: () -> Float) {
    val background = PlezyColors.Background
    val backdropKey = hero.backdrops.firstOrNull()?.key ?: hero.poster?.key ?: hero.title
    Box(Modifier.fillMaxSize().layoutProbe("detail.backdrop", reportsFocus = false)) {
        CornerSpotlightBackdrop(
            key = backdropKey,
            backdrops = hero.backdrops,
            fallback = hero.poster,
            modifier = Modifier.fillMaxSize(),
            background = background,
        )
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = dim() }.background(background.copy(alpha = 0.62f)))
    }
}

/**
 * The cast as a row of names, each with the character played, after the viewing choices: each opens the actor's
 * titles ([MediaDetailStore.castRoute][com.edde746.plezy.presentation.detail.MediaDetailStore.castRoute]). They rest
 * on the translucent picture fill and take the focus fill without growth, as the season chips do. Harness names
 * `detail.cast.<i>`.
 */
@Composable
private fun TvCastRow(cast: List<CastUi>, focus: FocusMemory, intents: DetailIntents, modifier: Modifier) {
    val indices = remember(cast.size) { cast.indices.toList() }
    ShelfRow(T.discover.cast, indices, key = { it }, modifier = modifier.layoutProbe("detail.cast", reportsFocus = false)) { _, index ->
        val member = cast[index]
        val target = intents.store.castRoute(index)
        PlezySurface(
            onClick = { target?.let { intents.navigate(it) } },
            modifier = Modifier
                .heightIn(min = LocalPlezyDimens.current.chipHeight)
                .rememberFocus(focus, "cast/$index")
                .semantics { contentDescription = listOfNotNull(member.name, member.role).joinToString(", ") }
                .layoutProbe("detail.cast.$index"),
            shape = CircleShape,
            // The dark picture fill whatever the theme, so white content, as an OVER_PICTURE button's.
            color = PlezyColors.PictureButton,
            contentColor = Color.White,
            contentAlignment = Alignment.Center,
            grows = false,
        ) {
            // The chip says the name and the character itself.
            Row(Modifier.widthIn(max = CastChipMaxWidth).padding(horizontal = 18.dp, vertical = 8.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(member.name, style = MaterialTheme.typography.labelLarge.contentDirection(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                // Muted from the chip's own content colour, so it stays readable on the white focus fill too.
                member.role?.let { Text(it, style = MaterialTheme.typography.labelLarge.contentDirection(), color = PlezyColors.MutedContent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
            }
        }
    }
}

/** The widest a cast name chip grows. */
private val CastChipMaxWidth = 360.dp
