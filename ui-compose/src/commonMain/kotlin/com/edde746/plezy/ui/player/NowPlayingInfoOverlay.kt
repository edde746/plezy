package com.edde746.plezy.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.edde746.plezy.presentation.player.ControlsScrim
import com.edde746.plezy.presentation.player.NowPlayingInfoState
import com.edde746.plezy.presentation.player.TimelineState
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyColors
import com.edde746.plezy.ui.theme.contentDirection
import kotlinx.coroutines.flow.StateFlow

private val RatingBorderShape = RoundedCornerShape(4.dp)
private val NowPlayingPanelShape = RoundedCornerShape(16.dp)

/**
 * Metadata Now Playing Info card raised by the TV remote Info / Guide key or shortcut while watching.
 * Shows cover art, series/episode or movie title, live clock + Ends-At, content rating,
 * quality/stream badges, active chapter, synopsis, and a live progress bar.
 *
 * Timeline collection is isolated to [NowPlayingEndsAt] and [NowPlayingProgress] so 1Hz/60Hz
 * playhead ticks never recompose the poster, title, badges, or synopsis.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NowPlayingInfoCard(
    info: NowPlayingInfoState,
    hdr: Boolean,
    timeline: StateFlow<TimelineState>,
    modifier: Modifier = Modifier,
) {
    val coverArtSize = LocalAppearance.current.overlayCoverArtSize
    val currentChapter = info.currentChapterTitle
    val onVideo = PlezyColors.OnVideo

    CompositionLocalProvider(LocalContentColor provides onVideo) {
        Box(
            modifier
                .layoutProbe("player.nowPlayingInfo", reportsFocus = false)
                .widthIn(max = 960.dp)
                .fillMaxWidth()
                .shadow(16.dp, NowPlayingPanelShape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(NowPlayingPanelShape)
                .background(PlezyColors.Surface.copy(alpha = ControlsScrim.alpha(0.88f, hdr)))
                .border(1.dp, onVideo.copy(alpha = 0.16f), NowPlayingPanelShape)
                .padding(horizontal = 22.dp, vertical = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OverlayCoverArt(
                    posterUrl = info.posterUrl,
                    size = coverArtSize,
                    trailingSpacing = 18.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Header: series + primary title on left, live clock + Ends-At on right.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            info.seriesTitle?.let { series ->
                                Text(
                                    text = series,
                                    style = MaterialTheme.typography.titleSmall.contentDirection(),
                                    color = onVideo.copy(alpha = 0.72f),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = info.title,
                                style = MaterialTheme.typography.titleLarge.contentDirection(),
                                color = onVideo,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = info.currentTime,
                                style = MaterialTheme.typography.titleSmall.merge(TabularDigits),
                                color = onVideo.copy(alpha = 0.90f),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            if (!info.isLive) {
                                NowPlayingEndsAt(timeline)
                            }
                        }
                    }

                    // Content rating + metadata badges + active chapter.
                    val hasMeta = info.contentRating != null || info.badges.isNotEmpty() || currentChapter != null
                    if (hasMeta) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            info.contentRating?.let { rating ->
                                Box(
                                    Modifier
                                        .border(1.dp, onVideo.copy(alpha = 0.35f), RatingBorderShape)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = rating,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = onVideo.copy(alpha = 0.92f),
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            if (info.badges.isNotEmpty()) {
                                Text(
                                    text = info.badges.joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = onVideo.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (currentChapter != null) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = PlezyIcons.MenuBook,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = onVideo.copy(alpha = 0.72f),
                                    )
                                    Text(
                                        text = currentChapter,
                                        style = MaterialTheme.typography.bodySmall.contentDirection(),
                                        color = onVideo.copy(alpha = 0.85f),
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // Synopsis
                    info.summary?.let { summary ->
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium.contentDirection().copy(lineHeight = 19.sp),
                            color = onVideo.copy(alpha = 0.86f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // Live progress bar + elapsed / remaining / duration
                    if (!info.isLive) {
                        NowPlayingProgress(timeline)
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingEndsAt(timeline: StateFlow<TimelineState>) {
    val now by timeline.collectAsState()
    if (now.endsAt.isNotEmpty()) {
        Text(
            text = now.endsAt,
            style = MaterialTheme.typography.labelMedium.merge(TabularDigits),
            color = PlezyColors.OnVideoMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun NowPlayingProgress(timeline: StateFlow<TimelineState>) {
    val now by timeline.collectAsState()
    if (now.durationSeconds <= 0.0) return
    val frame = remember { mutableLongStateOf(0L) }
    val motion = now.motion
    LaunchedEffect(motion) {
        if (motion != null) while (true) withFrameNanos { frame.longValue = it }
    }
    val onVideo = PlezyColors.OnVideo
    // Time runs left to right on progress bars in every language so the bar fill matches its labels.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                frame.longValue
                val progress = now.progressNow().coerceIn(0f, 1f)
                val radius = CornerRadius(size.height / 2f)
                drawRoundRect(PlezyColors.ProgressTrack, cornerRadius = radius)
                if (progress > 0f) {
                    val playedWidth = size.width * progress
                    drawRoundRect(
                        color = onVideo,
                        size = Size(playedWidth, size.height),
                        cornerRadius = radius,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = now.position,
                    style = MaterialTheme.typography.labelMedium.merge(TabularDigits),
                    color = onVideo.copy(alpha = 0.82f),
                )
                Text(
                    text = if (now.remaining.isNotEmpty()) "${now.remaining} / ${now.duration}" else now.duration,
                    style = MaterialTheme.typography.labelMedium.merge(TabularDigits),
                    color = PlezyColors.OnVideoMuted,
                )
            }
        }
    }
}
