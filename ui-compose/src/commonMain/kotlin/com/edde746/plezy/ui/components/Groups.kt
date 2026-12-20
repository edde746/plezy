package com.edde746.plezy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.theme.LocalAppSkin
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyColors

/** The gap between the rows of a connected group. */
val GroupGap = 2.dp

/** The space above a group, apart from the gap a list leaves between its items: its [GroupHeader]'s top padding. */
val GroupSpacing = 12.dp

private val Outer = 20.dp
private val Inner = 5.dp

private val SingleShape = RoundedCornerShape(Outer)
private val TopShape = RoundedCornerShape(topStart = Outer, topEnd = Outer, bottomStart = Inner, bottomEnd = Inner)
private val BottomShape = RoundedCornerShape(topStart = Inner, topEnd = Inner, bottomStart = Outer, bottomEnd = Outer)
private val MiddleShape = RoundedCornerShape(Inner)

/**
 * The shape of the row at [index] of a connected group of [count] rows: 20 dp corners on the
 * group's outside, 5 dp between its rows, which stand [GroupGap] apart.
 */
fun groupShape(index: Int, count: Int): Shape = when {
    index == 0 && index == count - 1 -> SingleShape
    index == 0 -> TopShape
    index == count - 1 -> BottomShape
    else -> MiddleShape
}

/** A connected group of rows: [content] draws them (each with its [groupShape]), [GroupGap] apart. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GroupGap), content = content)
}

/** A group's heading above it ("Video", "Languages"), [GroupSpacing] below what is above it. */
@Composable
fun GroupHeader(text: String, modifier: Modifier = Modifier) {
    val typography = MaterialTheme.typography
    val skin = LocalAppSkin.current
    val style = remember(typography) { typography.titleSmall.copy(fontWeight = FontWeight.SemiBold) }
    Text(
        text,
        style = style,
        color = if (skin.isClassic) MaterialTheme.colorScheme.onSurfaceVariant else PlezyColors.Primary.copy(alpha = 0.90f),
        modifier = modifier.padding(start = 16.dp, top = GroupSpacing, bottom = 6.dp).semantics { heading() },
    )
}

/**
 * A row of a group: an optional [icon] (or [logo], a mark drawn in its own colours: a sign-in provider's; or [leading],
 * drawn in the icon's place: a theme's swatch, a service's mark), [title] with its [subtitle], then an optional [value]
 * and [trailing] content (a chevron, a switch, a stepper) beside them or under them ([TextAndTrailing]), on the
 * surfaceHigh fill in [shape]. Title, subtitle and value wrap in full. The [value] sits beside the title only while
 * the title keeps one line beside it; else it leads the subtitle. With [onClick] the whole row is the control
 * (focus fills it, as every control, and as a row of a list it doesn't grow); [selected] marks the section shown
 * beside a list in the accent's tint ([PlezyColors.AccentRest], as an on toggle rests); [destructive] rows (sign
 * out, delete) read in the error colour. [iconTint] paints the icon (an update waiting: the warning colour);
 * [subtitleLines] caps the subtitle's lines; [subtitleMonospace] sets it in a monospace face (a pattern). With
 * [valueBeside] the value always sits beside the title on one line, cut short with "…".
 */
@Composable
fun GroupRow(
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    subtitle: String? = null,
    value: String? = null,
    icon: ImageVector? = null,
    logo: Painter? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    destructive: Boolean = false,
    iconTint: Color? = null,
    subtitleLines: Int = Int.MAX_VALUE,
    subtitleMonospace: Boolean = false,
    valueBeside: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val compactTv = LocalPlezyDimens.current.focusGrows && !LocalAppSkin.current.isClassic
    val body: @Composable () -> Unit = {
        Row(
            Modifier.heightIn(min = if (compactTv) 48.dp else 56.dp).padding(
                start = 16.dp,
                end = if (trailing != null) 12.dp else 16.dp,
                top = if (compactTv) 8.dp else 10.dp,
                bottom = if (compactTv) 8.dp else 10.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (leading != null) {
                leading()
            } else if (logo != null) {
                Icon(logo, contentDescription = null, Modifier.size(22.dp), tint = Color.Unspecified)
            } else if (icon != null) {
                Icon(icon, contentDescription = null, Modifier.size(22.dp), tint = iconTint ?: PlezyColors.MutedContent)
            }
            val typography = MaterialTheme.typography
            val titleStyle = remember(typography) { typography.bodyLarge.copy(fontWeight = FontWeight.Medium) }
            val subtitleStyle = remember(typography, subtitleMonospace) {
                if (subtitleMonospace) typography.bodySmall.copy(fontFamily = FontFamily.Monospace) else typography.bodySmall
            }
            val valueStyle = typography.bodyMedium
            if (value == null || valueBeside) {
                GroupRowContent(
                    title = title,
                    titleStyle = titleStyle,
                    shownSubtitle = subtitle,
                    subtitleStyle = subtitleStyle,
                    subtitleLines = subtitleLines,
                    subtitleMonospace = subtitleMonospace,
                    shownValue = value,
                    valueStyle = valueStyle,
                    valueBeside = valueBeside,
                    trailing = trailing,
                    modifier = Modifier.weight(1f),
                )
            } else {
                // The value sits beside the title only while the title keeps one line beside it (and what trails); else
                // it leads the subtitle, as a long value does.
                BoxWithConstraints(Modifier.weight(1f)) {
                    val measurer = LocalCardText.current?.measurer ?: rememberTextMeasurer()
                    val density = LocalDensity.current
                    val hasTrailing = trailing != null
                    val bounded = constraints.hasBoundedWidth
                    val maxWidth = constraints.maxWidth
                    val beside = remember(title, value, titleStyle, valueStyle, hasTrailing, bounded, maxWidth, density, measurer) {
                        !bounded || with(density) {
                            val titleWidth = measurer.measure(title, titleStyle, maxLines = 1).size.width
                            val valueWidth = minOf(measurer.measure(value, valueStyle).size.width, ValueMaxWidth.roundToPx())
                            val end = if (hasTrailing) (TrailingGap + TrailingMark).roundToPx() else 0
                            titleWidth + TrailingGap.roundToPx() + valueWidth + end <= maxWidth
                        }
                    }
                    val shownValue = value.takeIf { beside }
                    val shownSubtitle = if (beside) subtitle else listOfNotNull(value, subtitle).joinToString("\n")
                    GroupRowContent(
                        title = title,
                        titleStyle = titleStyle,
                        shownSubtitle = shownSubtitle,
                        subtitleStyle = subtitleStyle,
                        subtitleLines = subtitleLines,
                        subtitleMonospace = subtitleMonospace,
                        shownValue = shownValue,
                        valueStyle = valueStyle,
                        valueBeside = false,
                        trailing = trailing,
                    )
                }
            }
        }
    }
    val color = if (selected) PlezyColors.AccentRest else PlezyColors.SurfaceHigh
    if (onClick != null) {
        PlezySurface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = color,
            contentColor = if (destructive) PlezyColors.Error else MaterialTheme.colorScheme.onSurface,
            enabled = enabled,
            selected = if (selected) true else null,
            grows = false,
        ) { body() }
    } else {
        Box(modifier.fillMaxWidth().background(color, shape)) { body() }
    }
}

/** A chevron at the end of a [GroupRow] that opens something. */
@Composable
fun RowScope.Chevron() {
    Icon(PlezyIcons.ChevronRight, contentDescription = null, tint = PlezyColors.MutedContent)
}

@Composable
private fun GroupRowContent(
    title: String,
    titleStyle: TextStyle,
    shownSubtitle: String?,
    subtitleStyle: TextStyle,
    subtitleLines: Int,
    subtitleMonospace: Boolean,
    shownValue: String?,
    valueStyle: TextStyle,
    valueBeside: Boolean,
    trailing: (@Composable RowScope.() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    TextAndTrailing(
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = titleStyle)
                if (shownSubtitle != null) {
                    Text(
                        shownSubtitle,
                        style = subtitleStyle,
                        color = PlezyColors.MutedContent,
                        maxLines = subtitleLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        trailing = {
            if (shownValue != null || trailing != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TrailingGap)) {
                    if (shownValue != null) {
                        Text(
                            shownValue,
                            style = valueStyle,
                            color = PlezyColors.MutedContent,
                            maxLines = if (valueBeside) 1 else Int.MAX_VALUE,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = ValueMaxWidth),
                        )
                    }
                    trailing?.invoke(this)
                }
            }
        },
        modifier = modifier,
        // A pattern breaks anywhere: its long run of code never pushes what trails under it.
        breakableText = subtitleMonospace,
    )
}

/**
 * A row's [text] and what trails it ([trailing]: a value, a switch, a stepper, a chevron, a button), the text wrapping
 * in full. The two sit side by side, centred on each other and [spacing] apart, while that leaves the text a column at
 * least [TEXT_MIN_EMS] of the rows' title size wide (about 16 characters: two or three words a line) and as wide as its
 * widest word. Otherwise (a narrow phone, a large font, a long word) [trailing] goes [STACK_GAP] under the text at the
 * row's end and the text takes the whole width, as Android's and iOS's own settings do at large text sizes. A
 * [trailing] that draws nothing takes no room. [text] and [trailing] are one layout node each. [breakableText] (code,
 * which wraps anywhere) keeps [trailing] beside it however long its words.
 *
 * The two are one focus group, so Up and Down from the rows around land on a control that trails the text (a stepper,
 * a button): Compose's search weighs how far off-centre a target lies, and alone at the row's end the control would
 * lose to a full-width row beyond it, whatever the text's wrap and the control's label made of its place.
 */
@Composable
fun TextAndTrailing(
    text: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 16.dp,
    breakableText: Boolean = false,
) {
    val titleSize = MaterialTheme.typography.bodyLarge.fontSize
    Layout(contents = listOf(text, trailing), modifier = modifier.focusGroup()) { (texts, trailings), constraints ->
        val words = texts.single()
        check(trailings.size <= 1) { "TextAndTrailing's trailing is ${trailings.size} layout nodes, not one" }
        val end = trailings.firstOrNull()?.measure(Constraints(maxWidth = constraints.maxWidth))
        if (end == null) {
            val placed = words.measure(constraints.copy(minHeight = 0))
            val height = maxOf(placed.height, constraints.minHeight)
            return@Layout layout(placed.width, height) { placed.placeRelative(0, (height - placed.height) / 2) }
        }
        val gap = spacing.roundToPx()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else words.maxIntrinsicWidth(Constraints.Infinity) + gap + end.width
        val column = width - gap - end.width
        val ems = (titleSize * TEXT_MIN_EMS).toPx()
        val fewest = if (breakableText) ems else maxOf(ems, words.minIntrinsicWidth(Constraints.Infinity).toFloat())
        if (column >= fewest) {
            val placed = words.measure(Constraints(minWidth = column, maxWidth = column))
            val height = maxOf(placed.height, end.height, constraints.minHeight)
            layout(width, height) {
                placed.placeRelative(0, (height - placed.height) / 2)
                end.placeRelative(width - end.width, (height - end.height) / 2)
            }
        } else {
            val placed = words.measure(Constraints(minWidth = width, maxWidth = width))
            val below = STACK_GAP.roundToPx()
            val height = maxOf(placed.height + below + end.height, constraints.minHeight)
            layout(width, height) {
                placed.placeRelative(0, 0)
                end.placeRelative(width - end.width, placed.height + below)
            }
        }
    }
}

/** The narrowest text column [TextAndTrailing] keeps beside what trails it, in ems of the rows' title size. */
private const val TEXT_MIN_EMS = 8

/** The space between a row's text and what trails it once that goes under the text. */
private val STACK_GAP = 8.dp

/** The space between a row's value and what trails it, and between the text and the value. */
private val TrailingGap = 16.dp

/** The width of the mark that trails a value (a chevron, the drop-down mark). */
private val TrailingMark = 24.dp

/** The widest a value beside a row's title gets before it wraps. */
private val ValueMaxWidth = 240.dp
