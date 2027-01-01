package com.edde746.plezy.ui.detail

import com.edde746.plezy.ui.components.ArtworkPlaceholder
import com.edde746.plezy.presentation.browse.PlaceholderKind
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import com.edde746.plezy.model.MediaRole
import com.edde746.plezy.presentation.detail.InfoLinkUi
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.ui.focus.DirectionalMoves
import androidx.compose.foundation.focusGroup
import com.edde746.plezy.ui.components.DetailLinkText
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.edde746.plezy.image.Artwork
import com.edde746.plezy.ui.components.DownloadMark
import com.edde746.plezy.ui.components.TextSheet
import com.edde746.plezy.ui.components.icon
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.browse.MenuExtra
import com.edde746.plezy.presentation.browse.MenuIcon
import com.edde746.plezy.presentation.browse.RowAction
import com.edde746.plezy.presentation.detail.CastUi
import com.edde746.plezy.presentation.detail.DetailActionsUi
import com.edde746.plezy.presentation.detail.DetailHeroUi
import com.edde746.plezy.presentation.detail.EpisodeDownloadUi
import com.edde746.plezy.presentation.detail.EpisodeRowUi
import com.edde746.plezy.presentation.detail.InfoRowUi
import com.edde746.plezy.presentation.detail.MediaDetailStore
import com.edde746.plezy.presentation.detail.MediaDetailUiState
import com.edde746.plezy.presentation.detail.SectionLoad
import com.edde746.plezy.presentation.ratings.inlineRatingBadges
import com.edde746.plezy.presentation.ratings.ratingsSemanticLabel
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.LocalWindowLayout
import com.edde746.plezy.ui.adaptive.WidthClass
import com.edde746.plezy.ui.components.IconButtonStyle
import com.edde746.plezy.ui.components.ItemMenuSection
import com.edde746.plezy.ui.components.SectionedItemMenu
import com.edde746.plezy.ui.components.ItemMenuEntry
import com.edde746.plezy.ui.components.LabelAutoSize
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.components.PlezyIconButton
import com.edde746.plezy.ui.components.PlezySurface
import com.edde746.plezy.ui.components.PosterCard
import com.edde746.plezy.ui.components.rowCardWidth
import com.edde746.plezy.ui.components.ShelfRow
import com.edde746.plezy.ui.components.menuGestures
import dev.edde746.focus.overlayOpener
import com.edde746.plezy.ui.downloads.DetailDownloadButton
import dev.edde746.focus.FocusMemory
import dev.edde746.focus.focusRing
import dev.edde746.focus.rememberFocus
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.icons.watchedIcon
import com.edde746.plezy.ui.image.LogoRecolour
import com.edde746.plezy.ui.image.RemoteImage
import com.edde746.plezy.ui.menu.anchorsMenus
import com.edde746.plezy.ui.navigation.LocalDock
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.components.NarrowHero
import com.edde746.plezy.ui.components.rising
import com.edde746.plezy.ui.ratings.RatingBadge
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors
import com.edde746.plezy.ui.theme.contentDirection
import com.edde746.plezy.ui.trackers.DetailWatchlistButton

/**
 * The item's clear logo (else its name) at the bottom of [box], centred or from the start ([centred]): the logo
 * aspect-fit in the box, the name in the page's headline size on as many lines as it takes, growing the box downwards
 * when taller. With a [slot] (narrow pages, [NarrowHero]) a logo's place is that tall, the logo standing on its foot and
 * reaching up out of it as tall as [box] lets it. A logo that fails to load gives its place to the name, on the same
 * foot. An episode's own title follows on a line of its own. [titleModifier] goes to the logo's or the name's box,
 * [nameModifier] to the name; [onLogo] hears whether the logo loaded. Harness names `detail.title`, `detail.logo`.
 */
@Composable
internal fun TitleArt(
    hero: DetailHeroUi,
    centred: Boolean,
    box: DpSize,
    titleModifier: Modifier = Modifier,
    slot: Dp? = null,
    nameModifier: Modifier = Modifier,
    onLogo: (Boolean) -> Unit = {},
) {
    val style = titleStyle().copy(textAlign = if (centred) TextAlign.Center else TextAlign.Start).contentDirection()
    val alignment = if (centred) Alignment.BottomCenter else Alignment.BottomStart
    val name = @Composable { Text(hero.title, nameModifier, style = style) }
    val logoPlace = when {
        hero.logo == null -> Modifier
        slot != null -> Modifier.height(slot)
        else -> Modifier.heightIn(min = box.height)
    }
    Column(horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
        Box(
            titleModifier.fillMaxWidth().then(logoPlace).layoutProbe("detail.title"),
            contentAlignment = alignment,
        ) {
            val logo = hero.logo
            if (logo == null) {
                name()
            } else {
                RemoteImage(
                    logo,
                    contentDescription = hero.title,
                    modifier = Modifier.then(if (slot != null) Modifier.rising(box.height) else Modifier)
                        .widthIn(max = box.width).fillMaxWidth().height(box.height).layoutProbe("detail.logo"),
                    contentScale = ContentScale.Fit,
                    alignment = alignment,
                    error = { Box(if (slot != null) Modifier.fillMaxSize() else Modifier.fillMaxWidth(), contentAlignment = alignment) { name() } },
                    logo = LogoRecolour.TITLE,
                    onResult = { _, loaded -> onLogo(loaded) },
                )
            }
        }
        hero.episodeTitle?.let {
            Text(
                it,
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, textAlign = if (centred) TextAlign.Center else TextAlign.Start),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The item's name's style where it stands for its logo ([TitleArt]). */
@Composable
internal fun titleStyle(): TextStyle = when {
    LocalAppearance.current.tv -> MaterialTheme.typography.headlineLarge
    LocalWindowLayout.current.widthClass == WidthClass.COMPACT -> MaterialTheme.typography.headlineMedium
    else -> MaterialTheme.typography.displaySmall
}

/** The metadata line: "S1 E4", the date or year, certification, duration, the edition, the quality labels and the genres. Harness name `detail.infoLine`. */
@Composable
internal fun MetaLine(hero: DetailHeroUi, centred: Boolean, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    val parts = hero.metadata + listOfNotNull(hero.edition) + hero.qualityLabels + hero.genres.take(MAX_GENRES)
    if (parts.isEmpty()) return
    Text(
        parts.joinToString(META_SEPARATOR),
        modifier.layoutProbe("detail.infoLine"),
        style = MaterialTheme.typography.bodyLarge,
        color = PlezyColors.TextMuted,
        textAlign = if (centred) TextAlign.Center else TextAlign.Start,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

private const val META_SEPARATOR = " · "
private const val MAX_GENRES = 3

/**
 * The ratings row under the metadata line: each score as its [RatingBadge], drawn plain in the store's order, on one
 * line that scrolls sideways where they run past the column, so scores that come after the item join the line rather
 * than adding one under it. Where the trackers' scores are still to come ([DetailHeroUi.ratingsLine]) the line is
 * there from the start, empty until they land. One element for screen readers. Harness name `ratings.strip`.
 */
@Composable
internal fun RatingsRow(hero: DetailHeroUi, centred: Boolean, tv: Boolean = false) {
    val badges = remember(hero.ratings) { inlineRatingBadges(hero.ratings) }
    if (badges.isEmpty() && !hero.ratingsLine) return
    val text = if (tv) {
        MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    } else {
        MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    }
    val mark = if (tv) 20.dp else 16.dp
    val label = remember(hero.ratings) { ratingsSemanticLabel(hero.ratings) }
    Row(
        // The scroll keeps fillMaxWidth's minimum: a line that fits is laid out across the column, centred where [centred].
        Modifier
            .fillMaxWidth()
            .layoutProbe("ratings.strip", reportsFocus = false)
            .clearAndSetSemantics { if (badges.isNotEmpty()) contentDescription = label }
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 24.dp else 16.dp, if (centred) Alignment.CenterHorizontally else Alignment.Start),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The line's height before its first score: a badge's, its mark beside an empty value.
        if (badges.isEmpty()) Text("", Modifier.heightIn(min = mark), style = text)
        for (badge in badges) RatingBadge(badge, mark, text, PlezyColors.Text)
    }
}

/**
 * Play: the primary pill, the play symbol and the store's label ("S1E4"), else Play or Resume; a long press plays from
 * the start where it resumes. [LocalPlezyDimens]' `controlHeight`
 * tall (an [ActionRow][com.edde746.plezy.ui.components.ActionRow]'s height in one), in [shape] (the start of a split
 * capsule beside its chevron, which keeps its size under focus as the chevron does, so the halves stay one capsule).
 * Harness name `detail.play`.
 */
@Composable
internal fun PlayButton(actions: DetailActionsUi, store: MediaDetailStore, modifier: Modifier = Modifier, shape: Shape = CircleShape) {
    val size = LocalPlezyDimens.current.controlHeight
    val label = actions.playLabel ?: if (actions.resume) T.common.resume else T.common.play
    PlezySurface(
        onClick = store::play,
        onLongClick = if (actions.resume) store::playFromStart else null,
        onLongClickLabel = if (actions.resume) T.mediaMenu.playFromBeginning else null,
        modifier = modifier.height(size).widthIn(min = PlayMinWidth).layoutProbe("detail.play"),
        shape = shape,
        color = PlezyColors.Primary,
        contentColor = PlezyColors.OnPrimary,
        contentAlignment = Alignment.Center,
        grows = shape != SplitStart,
        hitTarget = true,
    ) {
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(PlezyIcons.PlayArrow, contentDescription = null, Modifier.size(size * 0.5f))
            Text(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Play is at least this wide. */
internal val PlayMinWidth = 120.dp

/**
 * Play ([PlayButton]) with its chevron ([VersionsButton]) where it has one: one split capsule, Play its start and the
 * narrower chevron its end, a hairline between them, both the row's height; the chevron keeps its room where the label
 * is cut short. Focus keys `play` and `versions` in [focus].
 */
@Composable
internal fun PlaySplitButton(actions: DetailActionsUi, store: MediaDetailStore, focus: FocusMemory, play: FocusRequester? = null) {
    if (!actions.hasVersionMenu) {
        PlayButton(actions, store, Modifier.rememberFocus(focus, PLAY_KEY, play))
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        PlayButton(actions, store, Modifier.weight(1f, fill = false).rememberFocus(focus, PLAY_KEY, play), SplitStart)
        VersionsButton(actions, store, Modifier.rememberFocus(focus, "versions"))
    }
}

/** The start of Play's split capsule ([PlaySplitButton]); its end ([SplitEnd]) is [VersionsButton]'s. */
private val SplitStart = CapsuleEnd(start = true)

/** The end of Play's split capsule: [VersionsButton]'s. */
private val SplitEnd = CapsuleEnd(start = false)

/**
 * One end of a capsule, its two corners half the drawn height, so both ends of a split capsule round alike whatever
 * each half's width. A [RoundedCornerShape] can't: it scales its corners down to fit the shape's narrower side, which
 * on the chevron, narrower than it is tall, is its width.
 */
private class CapsuleEnd(private val start: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val round = CornerRadius(size.height / 2)
        val roundsLeft = start == (layoutDirection == LayoutDirection.Ltr)
        val left = if (roundsLeft) round else CornerRadius.Zero
        val right = if (roundsLeft) CornerRadius.Zero else round
        return Outline.Rounded(RoundRect(Rect(Offset.Zero, size), topLeft = left, topRight = right, bottomRight = right, bottomLeft = left))
    }
}

/**
 * Play's chevron, the end of Play's split capsule ([PlaySplitButton]), narrower than the row's circles but its end as
 * round as Play's start (half the height), a hairline at
 * its start: a menu of the item's versions where it has several, the one Play plays
 * checked, then where the server transcodes the Quality submenu, the quality Play plays at checked (with one version,
 * its qualities are the menu); a pick plays it. Shown where [DetailActionsUi.versions] or [DetailActionsUi.qualities]
 * has entries ([hasVersionMenu]). Harness names `detail.versions`, `detail.version.<i>`, `detail.version.quality`,
 * `detail.version.quality.<i>`.
 */
@Composable
internal fun VersionsButton(actions: DetailActionsUi, store: MediaDetailStore, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val size = LocalPlezyDimens.current.controlHeight
    Box {
        PlezySurface(
            onClick = { open = true },
            modifier = modifier.height(size).width(size * 0.8f).layoutProbe("detail.versions"),
            shape = SplitEnd,
            color = PlezyColors.Primary,
            contentColor = PlezyColors.OnPrimary,
            contentAlignment = Alignment.Center,
            grows = false,
            hitTarget = true,
        ) {
            Box(Modifier.align(Alignment.CenterStart).width(1.dp).fillMaxHeight(0.5f).background(LocalContentColor.current.copy(alpha = 0.3f)))
            Icon(PlezyIcons.KeyboardArrowDown, contentDescription = T.mediaMenu.playVersion, Modifier.size(size * 0.5f))
        }
        val versions = actions.versions.mapIndexed { index, name ->
            ItemMenuEntry(name, selected = index == actions.version, contentLabel = true) { store.playVersion(index) }
        }
        val qualities = actions.qualities.mapIndexed { index, name -> ItemMenuEntry(name, selected = index == actions.quality) { store.playQuality(index) } }
        val quality = ItemMenuEntry(T.videoControls.qualityColumnHeader, probe = "quality", icon = PlezyIcons.Tune, children = qualities)
        SectionedItemMenu(
            expanded = open,
            onDismiss = { open = false },
            // With one version, its qualities are the menu.
            sections = if (versions.isEmpty()) {
                listOf(ItemMenuSection(null, qualities))
            } else {
                listOfNotNull(ItemMenuSection(null, versions), ItemMenuSection(null, listOf(quality)).takeIf { qualities.isNotEmpty() })
            },
            probe = "detail.version",
            title = T.mediaMenu.playVersion,
        )
    }
}

/** Whether Play has its chevron ([VersionsButton]). */
internal val DetailActionsUi.hasVersionMenu: Boolean
    get() = versions.isNotEmpty() || qualities.isNotEmpty()

/** The action row's optional buttons, in the row's order; [row] the same button as the ⋮ menu knows it. */
internal enum class DetailAction(val row: RowAction) {
    TRAILER(RowAction.TRAILER),
    SHUFFLE(RowAction.SHUFFLE),
    DOWNLOAD(RowAction.DOWNLOAD),
    WATCHED(RowAction.WATCHED),
    WATCHLIST(RowAction.WATCHLIST),
}

/** The buttons a row of [shown] shows with Play's chevron where it has one: the ⋮ menu leaves their entries out. */
internal fun DetailActionsUi.onRow(shown: List<DetailAction>): Set<RowAction> =
    shown.mapTo(mutableSetOf()) { it.row }.apply { if (hasVersionMenu) add(RowAction.VERSIONS) }

/** The buttons the item offers ([DetailAction]s), in the row's order. */
@Composable
internal fun offeredActions(state: MediaDetailUiState, intents: DetailIntents): List<DetailAction> {
    val actions = state.actions
    // A movie's or show's button keeps its place from the page's first frame where the store reserved it.
    val watchlist = intents.watchlist?.let { store ->
        store.state.collectAsState().value != null ||
            (store.placeholder != null && (state.kind == MediaKind.MOVIE || state.kind == MediaKind.SHOW))
    } == true
    return buildList {
        if (actions.trailer) add(DetailAction.TRAILER)
        if (actions.shuffle) add(DetailAction.SHUFFLE)
        if (state.download != null) add(DetailAction.DOWNLOAD)
        if (actions.canMarkWatched) add(DetailAction.WATCHED)
        if (watchlist) add(DetailAction.WATCHLIST)
    }
}

/**
 * The buttons that fit [slots] round buttons beside Play (⋮ taking one where the item has its menu, [more]): the
 * watched toggle stays longest, then Shuffle, then the download, then the trailer and the watchlist, each still in ⋮'s
 * menu (online) once shed; in the row's order.
 */
internal fun fitActions(offered: List<DetailAction>, slots: Int, more: Boolean): List<DetailAction> {
    val room = (slots - if (more) 1 else 0).coerceAtLeast(0)
    val kept = KeepOrder.filter { it in offered }.take(room).toSet()
    return offered.filter { it in kept }
}

/** Which buttons stay longest as the row runs out of room. */
private val KeepOrder = listOf(DetailAction.WATCHED, DetailAction.SHUFFLE, DetailAction.DOWNLOAD, DetailAction.TRAILER, DetailAction.WATCHLIST)

/** One of the action row's round buttons over the picture. Harness names `detail.<trailer|shuffle|download|watched|watchlist>`. */
@Composable
internal fun ActionButton(action: DetailAction, state: MediaDetailUiState, intents: DetailIntents, modifier: Modifier = Modifier) {
    val store = intents.store
    when (action) {
        DetailAction.TRAILER ->
            PlezyIconButton(PlezyIcons.Trailer, T.tooltips.playTrailer, store::playTrailer, modifier.layoutProbe("detail.trailer"), style = IconButtonStyle.TONAL)
        DetailAction.SHUFFLE ->
            PlezyIconButton(PlezyIcons.Shuffle, T.tooltips.shufflePlay, store::shuffle, modifier.layoutProbe("detail.shuffle"), style = IconButtonStyle.TONAL)
        DetailAction.DOWNLOAD -> state.download?.let { DetailDownloadButton(it, store::pressDownload, modifier.anchorsMenus().layoutProbe("detail.download"), overPicture = true) }
        DetailAction.WATCHED -> PlezyIconButton(
            if (state.actions.watched) PlezyIcons.CheckCircle else watchedIcon(watched = false),
            if (state.actions.watched) T.tooltips.markAsUnwatched else T.tooltips.markAsWatched,
            store::toggleWatched,
            modifier.layoutProbe("detail.watched"),
            style = IconButtonStyle.TONAL,
            selected = state.actions.watched,
        )
        DetailAction.WATCHLIST -> intents.watchlist?.let { DetailWatchlistButton(it, modifier) }
    }
}

/** ⋮: the item's media menu (online only), without the entries of the buttons the row shows ([onRow]), opening at ⋮
 * rather than at the click's point ([anchorsMenus]). Harness name `detail.more`. */
@Composable
internal fun MoreButton(intents: DetailIntents, onRow: Set<RowAction>, modifier: Modifier = Modifier) {
    PlezyIconButton(PlezyIcons.MoreVert, T.common.options, { intents.openMenu(onRow) }, modifier.overlayOpener().anchorsMenus().layoutProbe("detail.more"), style = IconButtonStyle.TONAL)
}

/**
 * The overview: three lines, then More opens the rest (Less closes it again); More and Less take focus, Up from them
 * going to Play ([up]) and Left and Right staying. Text that fits is plain text and takes no focus. On TV More opens
 * the whole text in a sheet titled [title] instead: a page can't scroll through text taller than the screen. Harness
 * names `detail.overview`, of the toggle `detail.overviewMore`, of the sheet `detail.overview.sheet`.
 */
@Composable
internal fun Overview(text: String, title: String, focus: FocusMemory, up: FocusRequester?, modifier: Modifier = Modifier, lines: Int = 3) {
    val tv = LocalAppearance.current.tv
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    val open = expanded && !tv
    Column(modifier.fillMaxWidth().layoutProbe("detail.overview", reportsFocus = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium.contentDirection(),
            color = PlezyColors.TextMuted,
            maxLines = if (open) Int.MAX_VALUE else lines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) overflows = it.hasVisualOverflow },
        )
        if (overflows || open) {
            PlezySurface(
                onClick = { expanded = !expanded },
                modifier = Modifier
                    .offset(x = (-8).dp)
                    .overlayOpener()
                    .rememberFocus(focus, OVERVIEW_KEY)
                    .focusProperties {
                        if (up != null) this.up = up
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }
                    .layoutProbe("detail.overviewMore"),
                shape = MaterialTheme.shapes.small,
                // On TV a tonal pill at rest, as every text button there.
                color = if (LocalPlezyDimens.current.focusGrows) PlezyColors.TonalRest else Color.Transparent,
                hitTarget = true,
                grows = false,
            ) {
                Text(
                    if (open) T.discover.less else T.discover.more,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (tv && expanded) TextSheet(title, text, "detail.overview") { expanded = false }
    }
}

private const val OVERVIEW_KEY = "overview"

/**
 * The information block: studio, directors and rating, each its label over its value. One focus stop (a keyboard or a
 * D-pad reaches it, the page scrolling to it), its ring [StopInset] off its lines and outside the column, so its words
 * line up with the headings above; Up leaves it for the section above, Down for the bar docked under the page while one
 * shows ([LocalDock]), and the other keys stay. Not a stop at all without [focusStop] (a person's facts above their
 * titles, which Up from the titles passes). A value of names that open pages ([InfoRowUi.links]) has those names as the
 * stops instead ([InfoLinks]), the block scrolled into view whole as one takes focus. Harness name `detail.info`.
 */
@Composable
internal fun Information(
    rows: List<InfoRowUi>,
    modifier: Modifier = Modifier,
    focusStop: Boolean = true,
    focus: FocusMemory? = null,
    personRoute: (MediaRole) -> Route? = { null },
) {
    if (rows.isEmpty()) return
    val shape = RoundedCornerShape(12.dp)
    val names = rows.any { row -> row.links.any { link -> personRoute(link.credit) != null } }
    val whole = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    // The names gaining or losing their pages (the server coming or going) while the block has focus: the focus stays
    // in it, on the first name or on the block.
    val block = remember { FocusRequester() }
    val within = remember { booleanArrayOf(false) }
    val wasWithin = within[0]
    LaunchedEffect(names) { if (wasWithin) block.requestFocus() }
    val tracked = Modifier.onFocusChanged { within[0] = it.hasFocus }.focusRequester(block)
    val dock = LocalDock.current
    val stop = if (names) {
        tracked
            .bringIntoViewRequester(whole)
            .onFocusChanged { if (it.hasFocus) scope.launch { whole.bringIntoView() } }
            .focusGroup()
    } else {
        tracked
            // For the way back up from the dock.
            .then(if (focus != null && dock != null) Modifier.rememberFocus(focus, "info") else Modifier)
            .focusRing(shape)
            .focusProperties {
                down = dock ?: FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .focusable()
    }
    Column(
        modifier.layoutProbe("detail.info", reportsFocus = focusStop && !names)
            .then(if (focusStop) Modifier.bleed(StopInsetSide).then(stop).padding(StopInset) else Modifier.padding(vertical = 4.dp)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (row in rows) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(row.label, style = MaterialTheme.typography.labelLarge, color = PlezyColors.TextMuted)
                if (row.links.none { link -> personRoute(link.credit) != null }) {
                    Text(row.value, style = MaterialTheme.typography.bodyMedium.contentDirection())
                } else {
                    InfoLinks(row.links, focus, personRoute)
                }
            }
        }
    }
}

/**
 * [links], at least one of which has a page, set apart by [LinkGap] alone, wrapping: each whose [personRoute] (asked as
 * a cast card asks it) has a page a [DetailLinkText] that is a focus stop of its own (a keyboard's or a D-pad's), ringed
 * [LinkInset] past its word so the words stay where plain text has them and no ring meets the next name. Moving into
 * them (Down from the rail above) lands on the first; the keys toward the reading direction's end and start move to
 * the next and the previous of them, across wrapped lines too, and stop at the ends; Down goes where the
 * block's does. A name too long for a line wraps. Harness names `detail.info.<i>`.
 */
@Composable
private fun InfoLinks(links: List<InfoLinkUi>, focus: FocusMemory?, personRoute: (MediaRole) -> Route?) {
    val style = MaterialTheme.typography.bodyMedium.contentDirection()
    val color = LocalContentColor.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val below = LocalDock.current ?: FocusRequester.Cancel
    val requesters = remember(links.size) { List(links.size) { FocusRequester() } }
    val routes = links.map { link -> personRoute(link.credit) }
    val linked = links.indices.filter { routes[it] != null }
    FlowRow(
        Modifier
            .focusProperties {
                onEnter = { if (requestedFocusDirection in DirectionalMoves) requesters[linked.first()].requestFocus() }
            }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(LinkGap),
    ) {
        links.forEachIndexed { index, link ->
            Row {
                val at = linked.indexOf(index)
                val previous = linked.getOrNull(at - 1)?.let(requesters::get) ?: FocusRequester.Cancel
                val next = linked.getOrNull(at + 1)?.let(requesters::get) ?: FocusRequester.Cancel
                DetailLinkText(
                    link.text,
                    routes[index],
                    style,
                    color,
                    Modifier
                        .weight(1f, fill = false)
                        .bleed(LinkInset)
                        .then(if (focus != null) Modifier.rememberFocus(focus, "info/$index") else Modifier)
                        .focusRequester(requesters[index])
                        .focusRing(RoundedCornerShape(6.dp))
                        .focusProperties {
                            down = below
                            left = if (rtl) next else previous
                            right = if (rtl) previous else next
                        }
                        .padding(horizontal = LinkInset)
                        .layoutProbe("detail.info.$index"),
                    maxLines = Int.MAX_VALUE,
                    minLines = 1,
                    stop = true,
                )
            }
        }
    }
}

/** The room between a block of text that is a focus stop of its own and its lines: its ring's inset. */
private val StopInsetSide = 12.dp
private val StopInset = PaddingValues(horizontal = StopInsetSide, vertical = 8.dp)

/** A name's ring's room past its word ([InfoLinks]). */
private val LinkInset = 6.dp

/** The room between two names ([InfoLinks]): their rings stay [LinkGap] − 2 × [LinkInset] apart. */
private val LinkGap = 20.dp

/**
 * Cast as a row of round portraits ([ShelfRow]): each opens the actor's titles ([MediaDetailStore.personRoute]); Left and
 * Right move along the row, scrolling it, Up and Down leave it. Harness names `detail.cast.<i>`.
 */
@Composable
internal fun CastShelf(cast: List<CastUi>, focus: FocusMemory, intents: DetailIntents, modifier: Modifier = Modifier) {
    if (cast.isEmpty()) return
    val width = rowCardWidth(CardShape.POSTER) * 0.8f
    ShelfRow(T.discover.cast, cast.indices.toList(), key = { it }, modifier = modifier.layoutProbe("detail.cast", reportsFocus = false)) { _, index ->
        val member = cast[index]
        val target = member.credit?.let(intents.store::personRoute)
        PersonCard(member, width, target?.let { { intents.navigate(it) } }, Modifier.rememberFocus(focus, "cast/$index").layoutProbe("detail.cast.$index"))
    }
}

/**
 * A cast member [width] wide: a round portrait (the person icon without one), the name and the character. A name's
 * word too wide for the card (a large font) shrinks the name until each word fits a line whole.
 */
@Composable
internal fun PersonCard(cast: CastUi, width: Dp, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(width)
                .focusRing(CircleShape)
                .semantics { contentDescription = listOfNotNull(cast.name, cast.role).joinToString(", ") }
                .then(if (onClick == null) Modifier else Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)),
        ) {
            PersonPhoto(cast.image, Modifier.matchParentSize().clearAndSetSemantics {})
        }
        // Its line height in ems, so the lines stay together as the name shrinks.
        val name = MaterialTheme.typography.titleSmall.let { it.copy(lineHeight = (it.lineHeight.value / it.fontSize.value).em) }
        Text(
            cast.name,
            Modifier.padding(top = 6.dp).semantics { hideFromAccessibility() },
            style = name,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            autoSize = LabelAutoSize(name.fontSize, byWord = true),
        )
        cast.role?.let { Text(it, Modifier.semantics { hideFromAccessibility() }, style = MaterialTheme.typography.bodySmall, color = PlezyColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
    }
}

/** A person's photo filling [modifier]'s bounds in a circle, the person placeholder while there is none. */
@Composable
internal fun PersonPhoto(artwork: Artwork?, modifier: Modifier) {
    RemoteImage(
        artwork,
        contentDescription = null,
        modifier = modifier.clip(CircleShape),
        blank = PlezyColors.SurfaceHigh,
        error = { ArtworkPlaceholder(PlaceholderKind.PERSON) },
    )
}

/**
 * Trailers and extras as a row of wide cards: a card plays its extra; its menu (a long press, a right click, the Menu
 * key) is the extra's media menu. Harness names `detail.extra.<i>`.
 */
@Composable
internal fun ExtrasShelf(extras: List<MediaCardUi>, focus: FocusMemory, intents: DetailIntents, modifier: Modifier = Modifier) {
    if (extras.isEmpty()) return
    ShelfRow(T.discover.extras, extras, key = { it.id }, modifier = modifier.layoutProbe("detail.extras", reportsFocus = false)) { index, card ->
        PosterCard(
            card,
            onClick = { intents.store.playExtra(card.id) },
            modifier = Modifier.rememberFocus(focus, "extra/${card.id}").layoutProbe("detail.extra.$index"),
            shape = CardShape.WIDE,
            onLongClick = { intents.openExtraMenu(card.id) },
        )
    }
}

/**
 * An episode row of the detail's list ([EpisodeListRow]): its thumbnail (progress, a check once watched, blurred while
 * a spoiler), "4. Title", the metadata line, its download's state and [overviewLines] lines of summary, then its ⋮. A
 * click plays it; its menu (a long press, a right click, the Menu key, its ⋮) is the episode's media menu, offline too. Every row
 * rests alike, the on-deck one too (Play names it). Harness names `detail.episode.<id>` with its `.menu`.
 */
@Composable
internal fun EpisodeRow(row: EpisodeRowUi, focus: FocusMemory, intents: DetailIntents, thumbnailWidth: Dp, modifier: Modifier = Modifier, overviewLines: Int = 2) {
    val probe = "detail.episode.${row.id}"
    val openMenu = { intents.openEpisodeMenu(row.id) }
    EpisodeListRow(
        title = row.title,
        // Up to two lines, broken only between facts (no-break spaces inside each, and before its dot), so no fact is
        // cut short or split: its audio and size read whole on a phone.
        infoLine = row.metadata.joinToString("\u00A0· ") { it.replace(' ', '\u00A0') }.ifEmpty { null },
        infoLines = 2,
        overview = row.summary,
        overviewLines = overviewLines,
        onClick = { intents.store.playEpisode(row.id) },
        modifier = modifier
            .rememberFocus(focus, episodeFocusKey(row.id))
            .menuGestures(openMenu)
            .layoutProbe(probe),
        onLongClick = openMenu,
        trailing = {
            PlezyIconButton(PlezyIcons.MoreVert, T.common.options, openMenu, Modifier.overlayOpener().layoutProbe("$probe.menu"), style = IconButtonStyle.PLAIN, size = 32.dp)
        },
        ratings = row.ratings,
        badge = { row.download?.let { EpisodeDownloadMark(it) } },
    ) {
        EpisodeThumbnail(row.thumb, row.blurThumb, Modifier.width(thumbnailWidth), watched = row.watched, progress = row.progress?.toFloat())
    }
}

/** The focus key of the episode row or card [episodeId]. */
internal fun episodeFocusKey(episodeId: String): String = "episode:$episodeId"

/** An episode's download: a small spinner while it is being queued, else its muted status icon; both name its state. */
@Composable
internal fun EpisodeDownloadMark(download: EpisodeDownloadUi) {
    val label = download.label
    if (download.queueing) {
        CircularProgressIndicator(Modifier.size(12.dp).semantics { label?.let { contentDescription = it } }, color = PlezyColors.TextMuted, strokeWidth = 1.5.dp)
        return
    }
    val status = download.status ?: return
    val downloading = status == DownloadedMediaStatus.DOWNLOADING
    CompositionLocalProvider(LocalContentColor provides if (status == DownloadedMediaStatus.FAILED) PlezyColors.Error else PlezyColors.TextMuted) {
        DownloadMark(status.icon, download.progress.takeIf { downloading }, size = 16.dp, contentDescription = label)
    }
}

/** The episodes' state while they aren't rows: a spinner, the error with Retry, or the empty text. */
@Composable
internal fun EpisodesState(state: MediaDetailUiState, intents: DetailIntents, modifier: Modifier = Modifier) {
    val episodes = state.episodes ?: return
    val store = intents.store
    val seasonsFailed = state.seasonsLoad == SectionLoad.ERROR
    when (episodes.load) {
        SectionLoad.LOADING -> SectionSpinner(modifier)
        SectionLoad.ERROR -> SectionRetry(
            if (seasonsFailed) T.messages.seasonsLoadFailed else T.messages.episodesLoadFailed,
            if (seasonsFailed) store::retrySeasons else store::retryEpisodes,
            modifier,
        )
        SectionLoad.EMPTY -> Text(
            if (state.seasonsLoad == SectionLoad.EMPTY) T.messages.noSeasonsFound else T.messages.noEpisodesFoundGeneral,
            modifier.fillMaxWidth().padding(vertical = 32.dp),
            color = PlezyColors.TextMuted,
            textAlign = TextAlign.Center,
        )
        SectionLoad.CONTENT -> Unit
    }
}

/** The episode list's tail: the next page loads as it comes into view (its spinner), or Retry after a failed page. */
@Composable
internal fun EpisodesTail(state: MediaDetailUiState, intents: DetailIntents, modifier: Modifier = Modifier) {
    val episodes = state.episodes ?: return
    when {
        episodes.moreFailed -> SectionRetry(T.messages.episodesLoadFailed, intents.store::retryEpisodes, modifier)
        episodes.hasMore -> {
            LaunchedEffect(episodes.rows.size) { intents.store.loadMoreEpisodes() }
            SectionSpinner(modifier)
        }
    }
}

@Composable
internal fun SectionSpinner(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(32.dp))
    }
}

/**
 * The item's full details failed to load while the card's item shows in their place: why ([message]) and Retry
 * ([onRetry]), [centred] under a centred headline. Harness name `detail.loadError`.
 */
@Composable
internal fun DetailsFailed(message: String, onRetry: () -> Unit, centred: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier.layoutProbe("detail.loadError", reportsFocus = false),
        horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(message, color = PlezyColors.TextMuted, textAlign = if (centred) TextAlign.Center else TextAlign.Start)
        PlezyButton(T.common.retry, onRetry, icon = PlezyIcons.Refresh)
    }
}

/** A section that failed: [message] and Retry ([onRetry]). */
@Composable
internal fun SectionRetry(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(message, color = PlezyColors.TextMuted, textAlign = TextAlign.Center)
        PlezyButton(T.common.retry, onRetry, icon = PlezyIcons.Refresh)
    }
}

/**
 * The detail's own entry at the top of its item's menu: Play from beginning for a show's or season's Play target (a
 * movie's or episode's is in the menu already). Harness name `menu.detail_play_from_beginning`.
 */
internal fun detailMenuExtras(store: MediaDetailStore, item: MediaItem): List<MenuExtra> {
    val actions = store.state.value.actions
    val playable = item.kind == MediaKind.MOVIE || item.kind == MediaKind.EPISODE
    return buildList {
        if (actions.resume && !playable) {
            add(MenuExtra("detail_play_from_beginning", T.mediaMenu.playFromBeginning, MenuIcon.REPLAY, leading = true) { store.playFromStart() })
        }
    }
}
