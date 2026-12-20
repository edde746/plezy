package com.edde746.plezy.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.edde746.plezy.settings.OverlayCoverArtSize
import com.edde746.plezy.ui.theme.PlezyColors

private val CoverArtShape = RoundedCornerShape(10.dp)

/** Poster dimensions for [OverlayCoverArtSize] matching player OSD and Now Playing cover art. */
internal fun OverlayCoverArtSize.dpSize(): DpSize = when (this) {
    OverlayCoverArtSize.OFF -> DpSize.Zero
    OverlayCoverArtSize.SMALL -> DpSize(56.dp, 84.dp)
    OverlayCoverArtSize.MEDIUM -> DpSize(84.dp, 126.dp)
    OverlayCoverArtSize.LARGE -> DpSize(116.dp, 174.dp)
}

/**
 * Poster cover art displayed on the video player OSD and the Now Playing Info overlay.
 * Renders nothing (including [trailingSpacing]) when [size] is [OverlayCoverArtSize.OFF],
 * [posterUrl] is blank, or image loading fails.
 */
@Composable
internal fun OverlayCoverArt(
    posterUrl: String?,
    size: OverlayCoverArtSize,
    modifier: Modifier = Modifier,
    trailingSpacing: Dp = 0.dp,
    onLoadFailed: (() -> Unit)? = null,
) {
    if (size == OverlayCoverArtSize.OFF || posterUrl.isNullOrBlank()) return
    var loadFailed by remember(posterUrl) { mutableStateOf(false) }
    if (loadFailed) return
    val dims = size.dpSize()
    val borderColor = PlezyColors.OnVideo.copy(alpha = 0.22f)
    val context = LocalPlatformContext.current
    val request = remember(context, posterUrl) {
        ImageRequest.Builder(context)
            .data(posterUrl)
            .crossfade(false)
            .build()
    }

    Box(
        modifier
            .padding(end = trailingSpacing)
            .size(dims)
            .shadow(12.dp, CoverArtShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(CoverArtShape)
            .background(PlezyColors.Surface)
            .border(1.dp, borderColor, CoverArtShape),
    ) {
        AsyncImage(
            model = request,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onError = {
                loadFailed = true
                onLoadFailed?.invoke()
            },
        )
    }
}
