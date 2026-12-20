package com.edde746.plezy.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.components.ClearLogoTitle
import com.edde746.plezy.ui.components.CornerSpotlightBackdrop
import com.edde746.plezy.ui.image.effectMillis
import com.edde746.plezy.ui.navigation.extendStart
import com.edde746.plezy.ui.navigation.navigationInset
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.LocalPlezyColors
import com.edde746.plezy.ui.theme.PlezyColors
import com.edde746.plezy.ui.theme.contentDirection

/**
 * Top-trailing corner spotlight fanart backdrop for the settled TV Home [card]: sharp artwork pinned to the
 * top-trailing corner and feathered smoothly on its leading and bottom edges into the theme background via
 * [CornerSpotlightBackdrop]. Reads [card] only inside this composable so focus moves never recompose Home's shelves.
 */
@Composable
internal fun HomeHeroBackdrop(modifier: Modifier = Modifier, card: () -> MediaCardUi?) {
    val item = card()
    val backdrops = item?.backdrops.orEmpty()
    val fallback = item?.artwork?.takeUnless { item.blurred }
    val firstArtKey = (backdrops.firstOrNull() ?: fallback)?.key.orEmpty()
    val tint = item?.accentColor?.let { Color(it).copy(alpha = 0.10f) }

    CornerSpotlightBackdrop(
        key = item?.id,
        backdrops = backdrops,
        fallback = fallback,
        modifier = modifier
            .extendStart(navigationInset)
            .fillMaxWidth()
            .fillMaxHeight(0.74f)
            .layoutProbe("home.backdrop", reportsFocus = false)
            .testTag("home.backdrop")
            .semantics { stateDescription = firstArtKey },
        widthFraction = 0.72f,
        tint = tint,
        topScrimAlpha = 0.30f,
    )
}

/**
 * Non-focusable TV Home spotlight info block showing the settled [card]'s ClearLogo (or bold title),
 * episode/metadata line, compact quality & localized time-left badges, and 3-line plot summary.
 */
@Composable
internal fun HomeHeroInfo(card: () -> MediaCardUi?, modifier: Modifier = Modifier) {
    val item = card()
    val appearance = LocalAppearance.current
    val accent = PlezyColors.Primary
    val fadeInMs = effectMillis(180)
    val fadeOutMs = effectMillis(130)

    Box(
        modifier = modifier
            .clearAndSetSemantics {}
            .layoutProbe("home.hero.info", reportsFocus = false),
        contentAlignment = Alignment.TopStart,
    ) {
        AnimatedContent(
            targetState = item,
            transitionSpec = {
                fadeIn(tween(fadeInMs)) togetherWith fadeOut(tween(fadeOutMs))
            },
            contentKey = { it?.id },
            label = "homeHeroInfo",
        ) { shown ->
            if (shown == null) return@AnimatedContent
            Column(
                modifier = Modifier.widthIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ClearLogoTitle(
                    logo = shown.logo,
                    showClearLogo = appearance.showClearLogo,
                    width = 320.dp,
                    height = 66.dp,
                    alignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier.widthIn(max = 360.dp).height(66.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        HeroTitleText(shown.title)
                    }
                }

                // Metadata + episode caption + quality/time badges on one compact line (deduplicated for Watchlist cards).
                val primaryMeta = shown.metadata?.takeIf { it.isNotBlank() }
                val episodeOrCaption = shown.caption?.takeIf { cap ->
                    cap.isNotBlank() &&
                        (primaryMeta == null || (!primaryMeta.contains(cap, ignoreCase = true) && !cap.contains(primaryMeta, ignoreCase = true)))
                }
                val minsLeft = shown.minutesLeft?.takeIf { it > 0 }
                val hasMetaRow = episodeOrCaption != null || primaryMeta != null ||
                    shown.qualityLabels.isNotEmpty() || minsLeft != null ||
                    !shown.spotlightNote.isNullOrBlank()
                if (hasMetaRow) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (episodeOrCaption != null) {
                            Text(
                                episodeOrCaption,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold).contentDirection(),
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (primaryMeta != null) {
                            Text(
                                primaryMeta,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium).contentDirection(),
                                color = PlezyColors.Text.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (minsLeft != null) {
                            HeroBadge(T.discover.minutesLeft(minutes = minsLeft.toString()), accent = accent)
                        }
                        for (label in shown.qualityLabels.take(3)) {
                            HeroBadge(label)
                        }
                        shown.spotlightNote?.takeIf { it.isNotBlank() }?.let { note ->
                            Text(
                                note,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = PlezyColors.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                }

                shown.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 20.sp).contentDirection(),
                        color = PlezyColors.Text.copy(alpha = 0.80f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroTitleText(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, lineHeight = 32.sp).contentDirection(),
        color = PlezyColors.Text,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

private val HeroBadgeShape = RoundedCornerShape(4.dp)

@Composable
private fun HeroBadge(label: String, accent: Color? = null) {
    val isDark = LocalPlezyColors.current.isDark
    val neutralBase = if (isDark) Color.White else PlezyColors.Text
    val bg = accent?.copy(alpha = if (isDark) 0.20f else 0.14f) ?: neutralBase.copy(alpha = if (isDark) 0.14f else 0.10f)
    val border = accent?.copy(alpha = 0.48f) ?: neutralBase.copy(alpha = 0.26f)
    val fg = accent ?: PlezyColors.Text
    Box(
        Modifier
            .background(bg, HeroBadgeShape)
            .border(1.dp, border, HeroBadgeShape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
        )
    }
}
