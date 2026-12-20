package com.edde746.plezy.ui.components

import dev.edde746.focus.overlayOpener
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.layout.Row
import com.edde746.plezy.presentation.browse.CardLink
import com.edde746.plezy.presentation.browse.FailedArtwork
import com.edde746.plezy.presentation.browse.primaryArtwork
import com.edde746.plezy.presentation.browse.retryArtwork
import com.edde746.plezy.presentation.navigation.Route
import dev.edde746.focus.isFocusVisible
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import com.edde746.plezy.ui.app.LocalPlezyPlatform
import kotlinx.coroutines.delay
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.largeFontScale
import dev.edde746.focus.focusRing
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.image.RemoteImage
import com.edde746.plezy.ui.image.reducedEffects
import com.edde746.plezy.ui.theme.LocalAppSkin
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors
import com.edde746.plezy.ui.theme.SkinnedFocusScope
import com.edde746.plezy.ui.theme.contentDirection
import com.edde746.plezy.ui.theme.hyphenated
import com.edde746.plezy.ui.theme.posterGlassOverlay
import com.edde746.plezy.ui.theme.skinnedArtworkFocus
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth

/** Width ÷ height of a card's artwork in [this] shape. */
val CardShape.aspectRatio: Float get() = aspect.toFloat()

/**
 * An item as a card: its artwork in [shape] ([CardArtwork]: a circle for an artist), then its title on [titleLines]
 * lines (a grid's at its density: `GridLayout.titleLines`) and its caption on one more (both preformatted by the store;
 * the title and a caption's season open their detail on a click or a tap, [DetailLinkText]; the lines stay reserved,
 * under the caption, where the text is shorter or there is none, so the cards of a row or a grid keep one height and
 * the caption sits right under its title); at a large font scale
 * ([largeFontScale]) two lines each at least. A word wider than the card breaks between syllables ([hyphenated]). In a
 * grid, pass `Modifier.fillMaxWidth()` to fill the cell.
 *
 * Focusable and clickable as one element, with the focus ring on the artwork and, on TV, its growth; focus scrolls the
 * whole card into view, the text under the artwork too. [onClick] opens it
 * (a tap, a click, Select), [onLongClick] is its menu: a long press, a held Select, a right click or the Menu key
 * ([menuGestures]). Screen readers take that element alone: named by the title, its state the caption, the progress or
 * "watched", the unwatched count and the quality labels ([cardState]), then [position] (where it sits in a grid: "Row 2
 * of 5, column 3 of 4"); the text under it is hidden from them. Without [caption] the card is the artwork alone; on TV
 * the room stays and the focused card alone shows its caption, so the row keeps its height as the focus moves. Under a
 * remote or a keyboard, the focused card's title scrolls when it is cut short ([CardLabel]).
 */
@Composable
fun PosterCard(
    item: MediaCardUi,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    shape: CardShape = item.shape,
    onLongClick: (() -> Unit)? = null,
    width: Dp = rowCardWidth(shape),
    caption: Boolean = true,
    position: String? = null,
    titleLines: Int = 1,
) {
    val dimens = LocalPlezyDimens.current
    val skin = LocalAppSkin.current
    val appearance = LocalAppearance.current
    val reduced = reducedEffects
    val tv = dimens.focusGrows
    val cardRadius = if (!skin.isClassic) skin.cardRadius else 12.dp
    val corner = when {
        item.placeholder.circular -> CircleShape
        !skin.isClassic -> skin.cardShape
        else -> MaterialTheme.shapes.medium
    }
    val focus = remember { mutableStateOf(false) }
    val focusVisible = isFocusVisible()
    val showFocus: () -> Boolean = remember(focus, focusVisible) { { focus.value && focusVisible } }
    val useSkinBorder = !skin.isClassic && !item.placeholder.circular
    val state = remember(item, position) {
        val cardState = item.cardState()
        when {
            cardState != null && position != null -> "$cardState, $position"
            cardState != null -> cardState
            else -> position
        }
    }
    Column(modifier.width(width).then(InViewOnFocusElement(focus))) {
        SkinnedFocusScope(useSkinBorder) {
            CardArtwork(
                item,
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(shape.aspectRatio)
                    .skinnedArtworkFocus(
                        corner = corner,
                        cornerRadius = cardRadius,
                        skin = skin,
                        useSkinBorder = useSkinBorder,
                        focused = showFocus,
                        glowEnabled = appearance.focusGlow && !reduced,
                    )
                    .semantics {
                        contentDescription = item.title
                        if (state != null) stateDescription = state
                    }
                    .then(if (onLongClick != null) Modifier.menuGestures(onLongClick) else Modifier)
                    .overlayOpener()
                    .then(
                        if (onClick != null) {
                            Modifier.combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick)
                        } else {
                            Modifier.focusable()
                        },
                    )
                    // The card's own semantics alone, without a node for the image or the labels inside (they add nothing
                    // to it): an accessibility service walks every node again on each frame a grid scrolls.
                    .clearAndSetSemantics {},
                corner,
                // The card's clip above (around its click, so the press ripple is rounded) already clips the artwork.
                clip = false,
                focused = showFocus,
                cornerRadius = cardRadius,
            )
        }
        if (!caption && !tv) return@Column
        // On TV the focused artwork grows: keep room so its border/glow clears the title below it.
        Spacer(Modifier.height(if (tv) 10.dp else 6.dp))
        val lines = if (largeFontScale()) 2 else 1
        // A TV card without its caption keeps the room, shown while focused.
        val shown = caption || focus.value
        val cardText = LocalCardText.current ?: rememberCardText()
        val titleStyle = cardText.titleStyle
        val captionStyle = cardText.captionStyle
        val captionText = item.caption.orEmpty()
        val links = item.titleLink != null || item.captionLink?.let { captionText.startsWith(it.prefix) } == true
        if (links && LocalOpenRoute.current != null && !isFocusVisible()) {
            // Links under a pointer or a touch; the text under the artwork is hidden from screen readers: one cleared
            // node, not one per line.
            val alpha = if (shown) Modifier else Modifier.alpha(0f)
            // The title's reserved lines as room under the caption (a one-line title keeps its caption close), behind.
            Box(Modifier.clearAndSetSemantics {}) {
                Column(Modifier.alpha(0f)) {
                    Text("", style = titleStyle, minLines = maxOf(lines, titleLines))
                    Text("", style = captionStyle, minLines = lines)
                }
                Column {
                    DetailLinkText(item.title, item.titleLink, titleStyle, LocalContentColor.current, alpha, maxOf(lines, titleLines), minLines = lines)
                    LinkedLine(captionText, item.captionLink, captionStyle, PlezyColors.TextMuted, alpha, lines)
                }
            }
        } else {
            CardLabel(
                listOf(
                    LabelLine(item.title, titleStyle, LocalContentColor.current, maxOf(lines, titleLines)),
                    LabelLine(captionText, captionStyle, PlezyColors.TextMuted, lines, item.captionLink?.prefix),
                ),
                shown,
                focused = { focus.value },
            )
        }
    }
}

/**
 * An item's artwork in [modifier]'s bounds, clipped to [shape] (by [modifier] itself without [clip]: one clip, one
 * layer): the image over the raised fill while it loads, its
 * fallback once it fails, blurred while a spoiler, its placeholder when there is none ([ArtworkPlaceholder]); over it its quality labels (or a catalog title's availability) down the
 * top start corner, the watched check or the unwatched count at the top end, and the watch progress along the foot
 * ([ArtworkProgress]); an artist has neither check, count nor progress.
 */
@Composable
fun CardArtwork(
    item: MediaCardUi,
    modifier: Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    clip: Boolean = true,
    focused: () -> Boolean = { false },
    cornerRadius: Dp = 12.dp,
) {
    val fill = PlezyColors.SurfaceHigh
    val appearance = LocalAppearance.current
    val skin = LocalAppSkin.current
    val reduced = reducedEffects
    // The fill is the image's blank: under an opaque poster it would be drawn for nothing on every frame.
    Box(if (clip) modifier.clip(shape) else modifier) {
        val primary = item.primaryArtwork
        val retry = item.retryArtwork
        RemoteImage(
            artwork = primary,
            contentDescription = null,
            modifier = Modifier
                .matchParentSize()
                .posterGlassOverlay(
                    enabled = appearance.posterGlassEffect,
                    opacityPercent = appearance.posterGlassOpacity,
                    cornerRadius = cornerRadius,
                    skin = skin,
                    lightDirection = appearance.posterGlassLightDirection,
                    focused = focused,
                    circular = item.placeholder.circular,
                    reducedEffects = reduced,
                ),
            blank = fill,
            blankUnderAlpha = true,
            fallbackArtwork = retry,
            blurred = item.blurred,
            // A primary that failed is remembered, so the next card of it starts on the fallback.
            onResult = { tried, loaded -> if (!loaded && retry != null && tried == primary) FailedArtwork.remember(tried) },
            error = { ArtworkPlaceholder(item.placeholder) },
        )
        if (item.qualityLabels.isNotEmpty()) {
            PosterBadges(item.qualityLabels, item.badgeShortForms, Modifier.align(Alignment.TopStart).padding(6.dp).clearAndSetSemantics {})
        }
        if (item.placeholder.circular) return@Box
        val count = item.unwatchedLabel
        when {
            item.watched -> Icon(
                PlezyIcons.CheckCircle,
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(WatchedBadgeFill, CircleShape),
                tint = Color.White,
            )
            count != null -> Badge(count, Modifier.align(Alignment.TopEnd).padding(6.dp).clearAndSetSemantics {}, emphasised = true)
        }
        item.progress?.let { ArtworkProgress(it.toFloat(), Modifier.matchParentSize()) }
    }
}

/**
 * Brings the card, its labels too, into view as focus comes into it, and keeps whether it has focus in [focused]: one
 * node, without a coroutine scope a card.
 */
private data class InViewOnFocusElement(val focused: MutableState<Boolean>) : ModifierNodeElement<InViewOnFocusNode>() {
    override fun create() = InViewOnFocusNode(focused)

    override fun update(node: InViewOnFocusNode) {
        node.focused = focused
    }
}

private class InViewOnFocusNode(var focused: MutableState<Boolean>) :
    Modifier.Node(),
    FocusEventModifierNode,
    LayoutModifierNode {
    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus == focused.value) return
        if (focusState.hasFocus) coroutineScope.launch { bringIntoView() }
        focused.value = focusState.hasFocus
    }

    // Lift the focused card above sibling cards in placement only (zero recomposition/remeasure) so its outer glow isn't covered.
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.place(0, 0, zIndex = if (focused.value) 1f else 0f)
        }
    }
}

/**
 * One line of a [CardLabel]: [text] in [style] and [color], at most [lines] lines and as many reserved; a [prefix] it
 * starts with (a [CardLink]'s) is laid out as [LinkedLine] lays it: on one line, the rest on one line after it.
 */
@Immutable
internal data class LabelLine(val text: String, val style: TextStyle, val color: Color, val lines: Int, val prefix: String? = null)

/**
 * A card's [lines] (its title over its caption) laid out and drawn as a column of [Text]s at its start would (each cut
 * short with an ellipsis, its lines reserved), by one element with no semantics: no layout node and no semantics node
 * per line, which a grid lays out, and an accessibility service walks, for every card it brings in as it scrolls.
 * Drawn while [shown]; the room stays either way.
 *
 * While [focused] (read here alone, so a focus move recomposes no more than the two labels) and the focus shows
 * ([isFocusVisible]: a remote's or a keyboard's, not a pointer's or a touch's), a title on one line that is cut short
 * scrolls after [MARQUEE_DELAY_MILLIS] ([basicMarquee], with [marqueeEdges]). Keeping the same [CardLabelElement]
 * until the marquee actually starts avoids tearing down and re-measuring the label on every focus move.
 */
@Composable
internal fun CardLabel(lines: List<LabelLine>, shown: Boolean, focused: () -> Boolean = { false }) {
    val text = LocalCardText.current ?: rememberCardText()
    val overflows = remember { mutableStateOf(false) }
    val canScroll = shown && lines.first().lines == 1 && focused() && isFocusVisible() && overflows.value
    val waited = if (canScroll) {
        produceState(false, lines.first().text) {
            delay(MARQUEE_DELAY_MILLIS)
            value = true
        }.value
    } else {
        false
    }
    val scrolls = if (waited) !LocalPlezyPlatform.current.reducedMotion else false
    if (!scrolls) {
        Spacer(CardLabelElement(lines, text, shown, overflows))
    } else {
        Box(Modifier.clearAndSetSemantics {}) {
            Spacer(CardLabelElement(lines, text, shown = true, overflows, hidesTitle = true))
            val title = lines.first()
            Text(
                title.text,
                Modifier.fillMaxWidth().marqueeEdges().basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 0),
                color = title.color,
                style = title.style,
                maxLines = 1,
            )
        }
    }
}

/** Fades out the first and last [MARQUEE_FADE] of a scrolling title's line: where its text leaves and comes back. */
private fun Modifier.marqueeEdges(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        if (size.width <= 0f) return@drawWithCache onDrawWithContent { drawContent() }
        val fade = (MARQUEE_FADE.toPx() / size.width).coerceAtMost(0.5f)
        val brush = Brush.horizontalGradient(0f to Color.Transparent, fade to Color.Black, 1f - fade to Color.Black, 1f to Color.Transparent)
        onDrawWithContent {
            drawContent()
            drawRect(brush, blendMode = BlendMode.DstIn)
        }
    }

/** How long a focused card's cut short title holds still before it scrolls ([ScrollingCardLabel]). */
internal const val MARQUEE_DELAY_MILLIS = 1000L

private val MARQUEE_FADE = 12.dp

/**
 * The text measurer [CardLabel]s lay out with, their cached card styles, and the heights [Text] reserves for a style's
 * lines beyond the first (as its minLines measures them: the height of two reference lines less one), measured once a
 * style.
 */
@Stable
internal class CardText(
    val measurer: TextMeasurer,
    val titleStyle: TextStyle,
    val captionStyle: TextStyle,
) {
    private val lineHeights = HashMap<TextStyle, FloatArray>()

    fun reservedHeight(style: TextStyle, lines: Int): Int {
        if (lines <= 1) return 0
        val (one, two) = lineHeights.getOrPut(style) {
            floatArrayOf(
                measurer.measure(REFERENCE_LINE, style, softWrap = false, maxLines = 1).multiParagraph.height,
                measurer.measure("$REFERENCE_LINE\n$REFERENCE_LINE", style, maxLines = 2).multiParagraph.height,
            )
        }
        return (one + (two - one) * (lines - 1)).roundToInt()
    }
}

/** The cards' shared [CardText] (a grid's, [MediaGrid]); without one each card has its own. */
internal val LocalCardText = staticCompositionLocalOf<CardText?> { null }

@Composable
internal fun rememberCardText(): CardText {
    val measurer = rememberTextMeasurer()
    val typography = MaterialTheme.typography
    val direction = LocalLayoutDirection.current
    return remember(measurer, typography, direction) {
        CardText(
            measurer = measurer,
            titleStyle = typography.titleSmall.contentDirection(direction).hyphenated(),
            captionStyle = typography.bodySmall.hyphenated(),
        )
    }
}

/**
 * Lays out and draws a [CardLabel]: its title left out of the drawing while [hidesTitle] (a scrolling title is drawn
 * over it); whether the title is cut short kept in [overflows], where one is given.
 */
private data class CardLabelElement(
    val lines: List<LabelLine>,
    val text: CardText,
    val shown: Boolean,
    val overflows: MutableState<Boolean>? = null,
    val hidesTitle: Boolean = false,
) : ModifierNodeElement<CardLabelNode>() {
    override fun create() = CardLabelNode(lines, text, shown, overflows, hidesTitle)

    override fun update(node: CardLabelNode) = node.update(lines, text, shown, overflows, hidesTitle)
}

private class CardLabelNode(
    private var lines: List<LabelLine>,
    private var text: CardText,
    private var shown: Boolean,
    private var overflows: MutableState<Boolean>?,
    private var hidesTitle: Boolean,
) : Modifier.Node(),
    LayoutModifierNode,
    DrawModifierNode {
    private var laid: List<LaidLine> = emptyList()
    private var tops = IntArray(0)

    fun update(lines: List<LabelLine>, text: CardText, shown: Boolean, overflows: MutableState<Boolean>?, hidesTitle: Boolean) {
        if (lines != this.lines || text !== this.text || overflows !== this.overflows) {
            this.lines = lines
            this.text = text
            this.overflows = overflows
            invalidateMeasurement()
        }
        if (shown != this.shown || hidesTitle != this.hidesTitle) {
            this.shown = shown
            this.hidesTitle = hidesTitle
            invalidateDraw()
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val results = lines.map { lay(it, constraints.maxWidth) }
        val tops = IntArray(lines.size)
        // Each line sits right under the text above it; the room a shorter text leaves goes under the last line, so a
        // one-line title keeps its caption close and the label stays as tall as its reserved lines.
        var top = 0
        var height = 0
        results.forEachIndexed { i, line ->
            tops[i] = top
            top += line.textHeight
            height += line.height
        }
        if (!sameParts(results, laid)) invalidateDraw()
        laid = results
        this@CardLabelNode.tops = tops
        overflows?.value = results.first().parts.first().hasVisualOverflow
        val w = constraints.constrainWidth(results.maxOfOrNull { it.width } ?: 0)
        val h = constraints.constrainHeight(height)
        val placeable = measurable.measure(Constraints.fixed(w, h))
        return layout(w, h) { placeable.place(0, 0) }
    }

    private fun lay(line: LabelLine, maxWidth: Int): LaidLine {
        val measurer = text.measurer
        val prefix = line.prefix?.takeIf { line.text.startsWith(it) }
        if (prefix == null) {
            val result = measurer.measure(line.text, line.style, TextOverflow.Ellipsis, maxLines = line.lines, constraints = Constraints(maxWidth = maxWidth))
            return LaidLine(listOf(result), result.size.width, maxOf(result.size.height, text.reservedHeight(line.style, line.lines)), result.size.height)
        }
        // As a row of two texts: the prefix, then the rest in the width left.
        val head = measurer.measure(prefix, line.style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = maxWidth))
        val left = (maxWidth - head.size.width).coerceAtLeast(0)
        val rest = measurer.measure(line.text.removePrefix(prefix), line.style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = left))
        val one = maxOf(head.size.height, rest.size.height)
        return LaidLine(listOf(head, rest), head.size.width + rest.size.width, one, one)
    }

    override fun ContentDrawScope.draw() {
        if (!shown) return
        val rtl = layoutDirection == LayoutDirection.Rtl
        laid.forEachIndexed { i, line ->
            if (i == 0 && hidesTitle) return@forEachIndexed
            // From the start edge: the left one, or the right one right to left.
            var x = if (rtl) size.width else 0f
            for (part in line.parts) {
                if (rtl) x -= part.size.width
                drawText(part, color = lines[i].color, topLeft = Offset(x, tops[i].toFloat()))
                if (!rtl) x += part.size.width
            }
        }
    }
}

/** A laid out [LabelLine]: its texts (a prefix's first), its room and the height its text takes of it. */
private class LaidLine(val parts: List<TextLayoutResult>, val width: Int, val height: Int, val textHeight: Int)

private fun sameParts(a: List<LaidLine>, b: List<LaidLine>): Boolean {
    if (a.size != b.size) return false
    for (i in a.indices) {
        if (a[i].parts != b[i].parts) return false
    }
    return true
}

/** The reference line [Text] measures its reserved lines with. */
private const val REFERENCE_LINE = "HHHHHHHHHH"

private val WatchedBadgeFill = Color.Black.copy(alpha = 0.55f)

private val ArtworkScrimColors = listOf(Color.Transparent, PlezyColors.ArtworkScrim)

/**
 * How much of an item is watched, over its artwork (a poster, a thumbnail; place it with `matchParentSize()`): a
 * rounded bar 4 dp high (TV 6) inset 8 dp from the left, right and bottom edges (TV 10), gradient on modern skins or
 * white on Classic themes, over a 30 % white track and bottom scrim.
 */
@Composable
fun ArtworkProgress(progress: Float, modifier: Modifier = Modifier) {
    val watched = progress.coerceIn(0f, 1f)
    val tv = LocalPlezyDimens.current.focusGrows
    val skin = LocalAppSkin.current
    val barHeight = if (tv) 6.dp else 4.dp
    val inset = if (tv) 10.dp else 8.dp
    Spacer(
        modifier.drawWithCache {
            val scrimTop = size.height * 0.7f
            val scrimBrush = Brush.verticalGradient(ArtworkScrimColors, startY = scrimTop, endY = size.height)
            val scrimOrigin = Offset(0f, scrimTop)
            val scrimSize = Size(size.width, size.height - scrimTop)
            val bar = barHeight.toPx()
            val insetPx = inset.toPx()
            val track = Size((size.width - insetPx * 2).coerceAtLeast(0f), bar)
            val origin = Offset(insetPx, size.height - insetPx - bar)
            val radius = CornerRadius(bar / 2)
            val rtl = layoutDirection == LayoutDirection.Rtl
            val fillWidth = if (watched > 0f) minOf(maxOf(track.width * watched, bar), track.width) else 0f
            val fillOrigin = if (fillWidth > 0f) {
                Offset(if (rtl) origin.x + track.width - fillWidth else origin.x, origin.y)
            } else {
                Offset.Zero
            }
            val fillSize = Size(fillWidth, bar)
            val gradientBrush = if (!skin.isClassic && fillWidth > 0f) {
                Brush.horizontalGradient(
                    colors = skin.timelineGradientColors,
                    startX = if (rtl) fillOrigin.x + fillSize.width else fillOrigin.x,
                    endX = if (rtl) fillOrigin.x else fillOrigin.x + fillSize.width,
                )
            } else {
                null
            }
            onDrawBehind {
                drawRect(scrimBrush, topLeft = scrimOrigin, size = scrimSize)
                drawRoundRect(PlezyColors.ArtworkProgressTrack, origin, track, radius)
                // A started item shows at least a round dot.
                if (fillWidth > 0f) {
                    if (gradientBrush != null) {
                        drawRoundRect(gradientBrush, fillOrigin, fillSize, radius)
                    } else {
                        drawRoundRect(PlezyColors.ArtworkProgressFill, fillOrigin, fillSize, radius)
                    }
                }
            }
        },
    )
}

/**
 * A blank card the size of a [PosterCard] of [shape] with its two caption lines, in the raised fill: a place for an
 * item still on its way (a shelf loading, a page of a grid not yet fetched). Each line keeps a text line's room in
 * its style ([BlankLine]), so the cards that take its place are as tall. Takes no focus.
 */
@Composable
fun BlankCard(shape: CardShape, modifier: Modifier = Modifier, width: Dp = rowCardWidth(shape)) {
    val fill = PlezyColors.SurfaceHigh
    val tv = LocalPlezyDimens.current.focusGrows
    val skin = LocalAppSkin.current
    val lines = if (largeFontScale()) 2 else 1
    val corner = if (!skin.isClassic) skin.cardShape else MaterialTheme.shapes.medium
    Column(modifier.width(width)) {
        Box(Modifier.fillMaxWidth().aspectRatio(shape.aspectRatio).background(fill, corner))
        Spacer(Modifier.height(if (tv) 10.dp else 6.dp))
        BlankLine(MaterialTheme.typography.titleSmall, lines, 0.7f, 12.dp)
        BlankLine(MaterialTheme.typography.bodySmall, lines, 0.4f, 10.dp)
    }
}

/** [lines] lines of text in [style], as much room as a card's line of it takes, with a bar of [fraction] its width. */
@Composable
private fun BlankLine(style: TextStyle, lines: Int, fraction: Float, bar: Dp) {
    Box(contentAlignment = Alignment.CenterStart) {
        Text("", style = style, minLines = lines, modifier = Modifier.fillMaxWidth().semantics { hideFromAccessibility() })
        Box(Modifier.fillMaxWidth(fraction).height(bar).background(PlezyColors.SurfaceHigh, MaterialTheme.shapes.extraSmall))
    }
}

/**
 * The card's state as a screen reader says it after its title: its caption, how much is watched (or "watched"), the
 * unwatched count and the quality labels; null when there is none of these.
 */
internal fun MediaCardUi.cardState(): String? {
    val progress = progress
    val unwatched = unwatchedLabel
    val hasWatchState = progress != null || watched
    // Common case (unwatched card with just a year caption and no badges): return caption directly without allocating.
    if (!hasWatchState && unwatched == null && qualityLabels.isEmpty()) return caption
    val parts = buildList {
        caption?.let(::add)
        when {
            progress != null -> add(T.accessibility.mediaCardPartiallyWatched(percent = (progress * 100).roundToInt().toString()))
            watched -> add(T.accessibility.mediaCardWatched)
        }
        unwatched?.let(::add)
        addAll(qualityLabels)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
}

/**
 * Opens a route: what a card's title and season links do ([MediaCardUi.titleLink], [MediaCardUi.captionLink]), the
 * app's navigator. Without one the links are plain text.
 */
val LocalOpenRoute = staticCompositionLocalOf<((Route) -> Unit)?> { null }

/**
 * [text] in at most [maxLines] lines (as many reserved) that opens [route]'s detail on a click or a tap ([LocalOpenRoute]):
 * the hand pointer and an underline on hover, announced as "View details". Under a keyboard or a remote (or without a
 * route) plain text: the card itself is what takes focus.
 */
@Composable
internal fun DetailLinkText(text: String, route: Route?, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1, minLines: Int = maxLines) {
    val open = LocalOpenRoute.current
    if (route == null || open == null || isFocusVisible()) {
        Text(text, modifier, color = color, style = style, maxLines = maxLines, minLines = minLines, overflow = TextOverflow.Ellipsis)
        return
    }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Text(
        text,
        modifier
            .pointerHoverIcon(PointerIcon.Hand)
            .focusProperties { canFocus = false }
            .clickable(hover, indication = null, onClickLabel = T.mediaMenu.viewDetails) { open(route) },
        color = color,
        style = if (hovered) style.copy(textDecoration = TextDecoration.Underline) else style,
        maxLines = maxLines,
        minLines = minLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** [text] in [maxLines] lines, its leading [CardLink.prefix] a [DetailLinkText] when [link] has one ("S2" of "S2 E5 · Title"). */
@Composable
internal fun LinkedLine(text: String, link: CardLink?, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1, minLines: Int = maxLines) {
    if (link == null || !text.startsWith(link.prefix)) {
        Text(text, modifier, style = style, color = color, maxLines = maxLines, minLines = minLines, overflow = TextOverflow.Ellipsis)
        return
    }
    Row(modifier) {
        DetailLinkText(link.prefix, link.route, style, color, maxLines = 1, minLines = 1)
        Text(text.removePrefix(link.prefix), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
