package com.edde746.plezy.ui.onboarding

import com.edde746.plezy.presentation.avatarColorOf
import com.edde746.plezy.presentation.initialOf
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.icons.pathNodes
import com.edde746.plezy.ui.image.RemoteImage

/**
 * The marks only the sign-in and connection screens draw: Plezy's own logo in its gradient and a few Material icons.
 */
internal object OnboardingMarks {
    /** Plezy's logo: the play triangle with its two waves, in its orange gradient (drawn in its own colours). */
    val Logo: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(defaultWidth = 108.dp, defaultHeight = 120.dp, viewportWidth = 358.32f, viewportHeight = 399.86f)
            .addGroup(translationY = -32f)
            .addPath(
                pathNodes(
                    "M335.65,192.66L68.01,38.14C37.78,20.69,0,42.5,0,77.41v309.04c0,34.91,37.78,56.72,68.01,39.27l267.64-154.52c30.23-17.45,30.23-61.08,0-78.54Z" +
                        "M255.53,276.8c-19.1,17.66-38.75,26.49-58.4,26.49s-39.29-8.83-58.39-26.49c-14.39-13.3-28.55-20.05-42.11-20.05s-27.72,6.75-42.1,20.05" +
                        "c-4.87,4.5-12.46,4.2-16.96-.67-4.5-4.86-4.2-12.45.67-16.95,38.2-35.33,78.59-35.33,116.79,0,14.38,13.3,28.55,20.04,42.1,20.04" +
                        "s27.72-6.74,42.11-20.04c4.86-4.5,12.46-4.21,16.95.66,4.5,4.87,4.21,12.46-.66,16.96Z" +
                        "M255.53,204.04c-19.1,17.67-38.75,26.5-58.4,26.5s-39.29-8.83-58.39-26.5c-14.39-13.3-28.55-20.04-42.11-20.04s-27.72,6.74-42.1,20.04" +
                        "c-4.87,4.5-12.46,4.21-16.96-.66s-4.2-12.46.67-16.96c38.2-35.32,78.59-35.32,116.79,0,14.38,13.3,28.55,20.05,42.1,20.05" +
                        "s27.72-6.75,42.11-20.05c4.86-4.5,12.46-4.2,16.95.67,4.5,4.86,4.21,12.45-.66,16.95Z",
                ),
                fill = Brush.linearGradient(
                    0f to Color(0xFFAB543A),
                    1f to Color(0xFFFF7E57),
                    start = Offset(22.67f, 425.72f),
                    end = Offset(201.83f, 115.4f),
                ),
                pathFillType = PathFillType.EvenOdd,
            )
            .clearGroup()
            .build()
    }

    val PersonAdd by icon(
        "M15,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM6,10V7H4v3H1v2h3v3h2v-3h3v-2H6z" +
            "M15,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z",
    )
    val QrCode by icon(
        "M3,11h8V3H3V11zM5,5h4v4H5V5zM3,21h8v-8H3V21zM5,15h4v4H5V15zM13,3v8h8V3H13zM19,9h-4V5h4V9zM19,19h2v2h-2V19z" +
            "M13,13h2v2h-2V13zM15,15h2v2h-2V15zM13,17h2v2h-2V17zM15,19h2v2h-2V19zM17,17h2v2h-2V17zM17,13h2v2h-2V13zM19,15h2v2h-2V15z",
    )

    private fun icon(pathData: String) = lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathNodes(pathData), fill = SolidColor(Color.Black))
            .build()
    }
}

/** Plezy's logo, [size] tall. */
@Composable
internal fun PlezyLogo(size: Dp, modifier: Modifier = Modifier) {
    Image(OnboardingMarks.Logo, contentDescription = null, modifier.size(size * (358.32f / 399.86f), size))
}

/**
 * A profile's round avatar, [size] wide: its picture ([url]), else (none, loading or failed) its initial in white on a
 * colour picked from its name; a badge at its lower end: a check on the [current] profile, else a lock when [locked].
 * [imageModifier] applies to the round picture alone (a focus ring), which the badge stays above.
 */
@Composable
internal fun ProfileAvatar(
    name: String,
    url: String?,
    size: Dp,
    locked: Boolean,
    modifier: Modifier = Modifier,
    current: Boolean = false,
    imageModifier: Modifier = Modifier,
) {
    Box(modifier.size(size)) {
        val initial: @Composable () -> Unit = {
            Box(Modifier.size(size).background(avatarColorOf(name)?.let { Color(it) } ?: MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                val fontSize = with(LocalDensity.current) { (size * 0.42f).toSp() }
                Text(initialOf(name), color = Color.White, fontSize = fontSize, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(imageModifier.size(size)) {
            RemoteImage(url, contentDescription = null, modifier = Modifier.size(size).clip(CircleShape), fallback = initial)
        }
        val badgeIcon = when {
            current -> PlezyIcons.Check
            locked -> PlezyIcons.Lock
            else -> null
        }
        if (badgeIcon != null) {
            val badge = size * 0.34f
            Box(
                Modifier.align(Alignment.BottomEnd).offset(2.dp, 2.dp).size(badge).background(MaterialTheme.colorScheme.surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(badgeIcon, contentDescription = null, Modifier.size(badge * 0.7f), tint = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
