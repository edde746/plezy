package com.edde746.plezy.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawModifierNode
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edde746.plezy.settings.GlassLightDirection
import com.edde746.plezy.settings.ThemeMode
import dev.edde746.focus.LocalFocusRingColor
import dev.edde746.focus.focusRing

/** Active/focused pill style in the left navigation rail / TV sidebar. */
enum class SidebarActiveStyle {
    CLASSIC,
    GLASS_ORB,
    GOLD_LEFT_BAR,
    NEON_GRADIENT_PILL,
    AMBER_PILL,
    SOLARIS_GRADIENT_PILL,
}

/** Precomputed per-skin colors, brushes, and shapes for video player OSD transport/chrome buttons. */
@Immutable
data class OsdButtonColors(
    val largeShape: Shape = CircleShape,
    val regularShape: Shape = CircleShape,
    val focusedBrush: Brush? = null,
    val largeBrush: Brush? = null,
    val focusedFill: Color = Color.Transparent,
    val largeFill: Color = Color.Transparent,
    val selectedFill: Color = Color.Transparent,
    val activeFill: Color = Color.Transparent,
    val filledFill: Color = Color.Transparent,
    val restFill: Color = Color.Transparent,
    val focusedBorder: Color = Color.Transparent,
    val largeBorder: Color = Color.Transparent,
    val restBorder: Color = Color.Transparent,
    val focusedIcon: Color = Color.White,
    val largeIcon: Color = Color.White,
    val restIcon: Color = Color.White,
)

private val SolarisGradientBrush = Brush.linearGradient(listOf(Color(0xFF4DD0C5), Color(0xFFFFB74D)))
private val NeonGradientBrush = Brush.linearGradient(listOf(Color(0xFFFF7A45), Color(0xFFFF2F7A)))
private val LiquidGlassOsdBacking = Color(0xEB0A0D13)
private val NeverFocused: () -> Boolean = { false }

/**
 * Composes an OSD panel's backing, vertical surface gradient, optional Liquid Glass sheen, and optional HDR darkening
 * into one single vertical gradient brush so skinned OSD panels paint in a single background pass.
 */
private fun buildOsdBrush(
    top: Color,
    bottom: Color,
    backing: Color?,
    withSheen: Boolean,
    hdrDarken: Boolean,
): Brush {
    val baseTop = backing?.let { top.compositeOver(it) } ?: top
    val baseBottom = backing?.let { bottom.compositeOver(it) } ?: bottom
    fun finish(color: Color): Color = if (hdrDarken) Color.Black.copy(alpha = 0.25f).compositeOver(color) else color
    return if (withSheen) {
        val mid = lerp(baseTop, baseBottom, 0.35f)
        Brush.verticalGradient(
            0.0f to finish(Color.White.copy(alpha = 0.12f).compositeOver(baseTop)),
            0.35f to finish(mid),
            1.0f to finish(Color(0xFFDCEBFF).copy(alpha = 0.05f).compositeOver(baseBottom)),
        )
    } else {
        Brush.verticalGradient(
            0.0f to finish(baseTop),
            1.0f to finish(baseBottom),
        )
    }
}

/**
 * Full visual skin specification: drives floating rounded/gradient sidebar geometry, gradient poster focus borders +
 * multi-tone glows, floating skinned video player OSD panels, custom button styles, and gradient timeline scrubbers.
 */
@Immutable
data class AppSkinSpec(
    val mode: ThemeMode,
    val isClassic: Boolean,
    val cardRadius: Dp = 12.dp,
    // Poster card gradient focus border and outer multi-tone glow
    val focusGradientColors: List<Color> = listOf(Color.White, Color.White),
    val focusGlowPrimary: Color = Color.White,
    val focusGlowSecondary: Color = Color.White,
    val focusBorderWidth: Dp = 2.5.dp,
    // Floating left sidebar geometry and styling
    val floatingSidebar: Boolean = false,
    val sidebarStartMargin: Dp = 0.dp,
    val sidebarVerticalMargin: Dp = 0.dp,
    val sidebarCollapsedRadius: Dp = 0.dp,
    val sidebarSurfaceColor: Color = Color.Transparent,
    val sidebarSurfaceEndColor: Color? = null,
    val sidebarBorderColor: Color? = null,
    val sidebarActiveStyle: SidebarActiveStyle = SidebarActiveStyle.CLASSIC,
    val sidebarActiveShadowAmbient: Color? = null,
    val sidebarActiveShadowSpot: Color? = null,
    val sidebarActiveForegroundColor: Color = Color.White,
    // Video player OSD panel, scrubber, and button styling
    val floatingOsd: Boolean = false,
    val compactTopPill: Boolean = false,
    val osdPanelRadius: Dp = 16.dp,
    val osdSurfaceColor: Color = Color(0xCC0D0E12),
    val osdSurfaceEndColor: Color? = null,
    val osdBorderColor: Color? = null,
    val osdAccentColor: Color = Color.White,
    val timelineGradientColors: List<Color> = listOf(Color.White, Color.White),
    val timelineThumbColor: Color = Color.White,
    val timelineThumbGlowColor: Color = Color.White,
    val timelineTrackHeight: Dp = 8.dp,
    val osdButtons: OsdButtonColors = OsdButtonColors(),
) {
    /** Precomputed rounded card shape matching [cardRadius]. */
    val cardShape: Shape = RoundedCornerShape(cardRadius)

    /** Precomputed OSD panel shape matching [osdPanelRadius]. */
    val osdPanelShape: Shape = RoundedCornerShape(osdPanelRadius)

    /** Precomputed vertical gradient brush for docked (non-floating) TV sidebar surfaces. */
    val sidebarSurfaceBrush: Brush = Brush.verticalGradient(listOf(sidebarSurfaceColor, sidebarSurfaceEndColor ?: sidebarSurfaceColor))

    private val isLiquidGlass: Boolean = mode == ThemeMode.LIQUID_GLASS
    private val osdBacking: Color? = if (isLiquidGlass) LiquidGlassOsdBacking else null
    private val osdBottomColor: Color = osdSurfaceEndColor ?: osdSurfaceColor

    private val osdPanelBrush: Brush = buildOsdBrush(osdSurfaceColor, osdBottomColor, osdBacking, withSheen = isLiquidGlass, hdrDarken = false)
    private val osdPanelHdrBrush: Brush = buildOsdBrush(osdSurfaceColor, osdBottomColor, osdBacking, withSheen = isLiquidGlass, hdrDarken = true)
    private val osdPanelReducedBrush: Brush = if (isLiquidGlass) {
        buildOsdBrush(osdSurfaceColor, osdBottomColor, osdBacking, withSheen = false, hdrDarken = false)
    } else {
        osdPanelBrush
    }
    private val osdPanelReducedHdrBrush: Brush = if (isLiquidGlass) {
        buildOsdBrush(osdSurfaceColor, osdBottomColor, osdBacking, withSheen = false, hdrDarken = true)
    } else {
        osdPanelHdrBrush
    }

    /** Precomputed single-pass OSD surface brush for normal/HDR and full/reduced visual effects. */
    internal fun osdSurfaceBrush(hdrDarken: Boolean, reducedEffects: Boolean): Brush = when {
        reducedEffects && hdrDarken -> osdPanelReducedHdrBrush
        reducedEffects -> osdPanelReducedBrush
        hdrDarken -> osdPanelHdrBrush
        else -> osdPanelBrush
    }

    /**
     * Composes the floating TV sidebar's dark backing, vertical skin gradient, and optional Liquid Glass sheen into
     * one single vertical gradient brush so the floating rail draws in one background pass.
     */
    internal fun floatingSidebarBrush(backing: Color, open: Boolean, reducedEffects: Boolean): Brush {
        val base = backing.copy(alpha = if (open) 0.96f else 0.90f)
        val top = sidebarSurfaceColor.compositeOver(base)
        val bottom = (sidebarSurfaceEndColor ?: sidebarSurfaceColor).compositeOver(base)
        if (sidebarActiveStyle != SidebarActiveStyle.GLASS_ORB || reducedEffects) {
            return Brush.verticalGradient(0.0f to top, 1.0f to bottom)
        }
        val mid1 = lerp(top, bottom, 0.26f)
        val mid2 = lerp(top, bottom, 0.45f)
        return Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = 0.14f).compositeOver(top),
            0.26f to Color.White.copy(alpha = 0.03f).compositeOver(mid1),
            0.45f to mid2,
            1.0f to Color(0xFFDCEBFF).copy(alpha = 0.06f).compositeOver(bottom),
        )
    }

    /** Precomputed horizontal gradient brush for modern timeline/progress bars. */
    val timelineBrush: Brush? = if (!isClassic && timelineGradientColors.size >= 2) {
        Brush.horizontalGradient(timelineGradientColors)
    } else {
        null
    }

    /** Precomputed active sidebar pill brush for gradient pill skins. */
    val sidebarActivePillBrush: Brush? = when (sidebarActiveStyle) {
        SidebarActiveStyle.SOLARIS_GRADIENT_PILL -> SolarisGradientBrush
        SidebarActiveStyle.NEON_GRADIENT_PILL -> NeonGradientBrush
        else -> null
    }

    companion object {
        val Classic = AppSkinSpec(
            mode = ThemeMode.OLED,
            isClassic = true,
            cardRadius = 12.dp,
        )

        val Solaris = AppSkinSpec(
            mode = ThemeMode.SOLARIS,
            isClassic = false,
            cardRadius = 8.dp,
            focusGradientColors = listOf(Color(0xFF4DD0C5), Color(0xFFFFB74D)),
            focusGlowPrimary = Color(0xFF4DD0C5),
            focusGlowSecondary = Color(0xFFFFB74D),
            focusBorderWidth = 3.dp,
            floatingSidebar = true,
            sidebarStartMargin = 10.dp,
            sidebarVerticalMargin = 16.dp,
            sidebarCollapsedRadius = 24.dp,
            sidebarSurfaceColor = Color(0xEA132834),
            sidebarSurfaceEndColor = Color(0xE00A1821),
            sidebarBorderColor = Color(0x4AF0A442),
            sidebarActiveStyle = SidebarActiveStyle.SOLARIS_GRADIENT_PILL,
            sidebarActiveShadowAmbient = Color(0xFFFFB74D),
            sidebarActiveShadowSpot = Color(0xFF4DD0C5),
            sidebarActiveForegroundColor = Color(0xFF0A0E14),
            floatingOsd = true,
            compactTopPill = false,
            osdPanelRadius = 26.dp,
            osdSurfaceColor = Color(0xE6132834),
            osdSurfaceEndColor = Color(0xDC0A1821),
            osdBorderColor = Color(0x52F0A442),
            osdAccentColor = Color(0xFF4DD0C5),
            timelineGradientColors = listOf(Color(0xFF4DD0C5), Color(0xFFFFB74D)),
            timelineThumbColor = Color(0xFFFFD27A),
            timelineThumbGlowColor = Color(0xFFF0A442),
            timelineTrackHeight = 9.dp,
            osdButtons = OsdButtonColors(
                largeShape = RoundedCornerShape(16.dp),
                regularShape = RoundedCornerShape(12.dp),
                focusedBrush = SolarisGradientBrush,
                largeBrush = SolarisGradientBrush,
                selectedFill = Color(0x552E5B6D),
                activeFill = Color(0x452A4C5E),
                filledFill = Color(0x381D3A48),
                restFill = Color(0x281D3A48),
                focusedBorder = Color.White.copy(alpha = 0.92f),
                largeBorder = Color.White.copy(alpha = 0.25f),
                restBorder = Color(0x424DD0C5),
                focusedIcon = Color(0xFF0A161D),
                largeIcon = Color(0xFF0A161D),
                restIcon = Color.White,
            ),
        )

        val AmbientChroma = AppSkinSpec(
            mode = ThemeMode.AMBIENT_CHROMA,
            isClassic = false,
            cardRadius = 8.dp,
            focusGradientColors = listOf(Color(0xFFFFD17A), Color(0xFFE08E2C)),
            focusGlowPrimary = Color(0xFFFFB74D),
            focusGlowSecondary = Color(0xFFE08E2C),
            focusBorderWidth = 3.dp,
            floatingSidebar = true,
            sidebarStartMargin = 10.dp,
            sidebarVerticalMargin = 16.dp,
            sidebarCollapsedRadius = 22.dp,
            sidebarSurfaceColor = Color(0xEA142732),
            sidebarSurfaceEndColor = Color(0xE00D1B24),
            sidebarBorderColor = Color(0x4570C4D4),
            sidebarActiveStyle = SidebarActiveStyle.AMBER_PILL,
            sidebarActiveShadowAmbient = Color(0xFFF0A442),
            sidebarActiveShadowSpot = Color(0xFFF0A442),
            sidebarActiveForegroundColor = Color(0xFF0A0E14),
            floatingOsd = true,
            compactTopPill = true,
            osdPanelRadius = 24.dp,
            osdSurfaceColor = Color(0xE6142834),
            osdSurfaceEndColor = Color(0xDC0E1D27),
            osdBorderColor = Color(0x407CC7D6),
            osdAccentColor = Color(0xFFF0A442),
            timelineGradientColors = listOf(Color(0xFFE08E2C), Color(0xFFFFCA6B)),
            timelineThumbColor = Color(0xFFFFBE55),
            timelineThumbGlowColor = Color(0xFFF0A442),
            timelineTrackHeight = 8.dp,
            osdButtons = OsdButtonColors(
                largeShape = RoundedCornerShape(14.dp),
                regularShape = RoundedCornerShape(11.dp),
                focusedFill = Color(0xFFFFCA6B),
                largeFill = Color(0xFFF0A442),
                selectedFill = Color(0x552E5D70),
                activeFill = Color(0x442A5366),
                filledFill = Color(0x38244D60),
                restFill = Color(0x2A224658),
                focusedBorder = Color.White.copy(alpha = 0.92f),
                largeBorder = Color(0x66FFD17A),
                restBorder = Color(0x3D8AD8E8),
                focusedIcon = Color(0xFF141E24),
                largeIcon = Color(0xFF141E24),
                restIcon = Color.White,
            ),
        )

        val CinemaNoir = AppSkinSpec(
            mode = ThemeMode.CINEMA_NOIR,
            isClassic = false,
            cardRadius = 6.dp,
            focusGradientColors = listOf(Color(0xFFFFD35A), Color(0xFFC78008)),
            focusGlowPrimary = Color(0xFFF5B82E),
            focusGlowSecondary = Color(0xFFC77E06),
            focusBorderWidth = 2.8.dp,
            floatingSidebar = false,
            sidebarStartMargin = 0.dp,
            sidebarVerticalMargin = 0.dp,
            sidebarCollapsedRadius = 0.dp,
            sidebarSurfaceColor = Color(0xF2060608),
            sidebarSurfaceEndColor = Color(0xF5020203),
            sidebarBorderColor = Color(0x36E5A00D),
            sidebarActiveStyle = SidebarActiveStyle.GOLD_LEFT_BAR,
            sidebarActiveForegroundColor = Color(0xFFE5A00D),
            floatingOsd = false,
            compactTopPill = false,
            osdPanelRadius = 10.dp,
            osdSurfaceColor = Color(0xD9050507),
            osdSurfaceEndColor = Color(0xF2020203),
            osdBorderColor = Color(0x45E5A00D),
            osdAccentColor = Color(0xFFE5A00D),
            timelineGradientColors = listOf(Color(0xFFC68107), Color(0xFFFFD257)),
            timelineThumbColor = Color(0xFFFFD566),
            timelineThumbGlowColor = Color(0xFFE5A00D),
            timelineTrackHeight = 9.dp,
            osdButtons = OsdButtonColors(
                focusedFill = Color(0xFFE5A00D),
                largeFill = Color(0xFF16161B),
                selectedFill = Color(0x48E5A00D),
                activeFill = Color(0x30E5A00D),
                filledFill = Color(0xE018181E),
                restFill = Color(0xCC121216),
                focusedBorder = Color(0xFFFFE082),
                largeBorder = Color(0xFFE5A00D),
                restBorder = Color(0x55E5A00D),
                focusedIcon = Color(0xFF0A0A0D),
                largeIcon = Color(0xFFFFD566),
                restIcon = Color.White,
            ),
        )

        val NeonHorizon = AppSkinSpec(
            mode = ThemeMode.NEON_HORIZON,
            isClassic = false,
            cardRadius = 8.dp,
            focusGradientColors = listOf(Color(0xFFFF7A45), Color(0xFFFF2F7A)),
            focusGlowPrimary = Color(0xFFFF6F4A),
            focusGlowSecondary = Color(0xFFFF2F7A),
            focusBorderWidth = 3.dp,
            floatingSidebar = true,
            sidebarStartMargin = 10.dp,
            sidebarVerticalMargin = 16.dp,
            sidebarCollapsedRadius = 22.dp,
            sidebarSurfaceColor = Color(0xC0191128),
            sidebarSurfaceEndColor = Color(0xB00E0A19),
            sidebarBorderColor = Color(0x4DFF6F4A),
            sidebarActiveStyle = SidebarActiveStyle.NEON_GRADIENT_PILL,
            sidebarActiveShadowAmbient = Color(0xFFFF2F7A),
            sidebarActiveShadowSpot = Color(0xFFFF7A45),
            sidebarActiveForegroundColor = Color(0xFF0B0812),
            floatingOsd = true,
            compactTopPill = true,
            osdPanelRadius = 24.dp,
            osdSurfaceColor = Color(0xC8171026),
            osdSurfaceEndColor = Color(0xBD0D0917),
            osdBorderColor = Color(0x54FF6F4A),
            osdAccentColor = Color(0xFFFF6F4A),
            timelineGradientColors = listOf(Color(0xFFFF8C42), Color(0xFFFF2F7A)),
            timelineThumbColor = Color(0xFFFF4D82),
            timelineThumbGlowColor = Color(0xFFFF2F7A),
            timelineTrackHeight = 7.dp,
            osdButtons = OsdButtonColors(
                focusedBrush = NeonGradientBrush,
                largeBrush = NeonGradientBrush,
                selectedFill = Color(0x52FF2F7A),
                activeFill = Color(0x3CFF6F4A),
                filledFill = Color(0x422B1B44),
                restFill = Color(0x3324183A),
                focusedBorder = Color.White.copy(alpha = 0.92f),
                largeBorder = Color.White.copy(alpha = 0.28f),
                restBorder = Color(0x4DFF6F4A),
                focusedIcon = Color(0xFF0B0812),
                largeIcon = Color(0xFF0B0812),
                restIcon = Color.White,
            ),
        )

        val LiquidGlass = AppSkinSpec(
            mode = ThemeMode.LIQUID_GLASS,
            isClassic = false,
            cardRadius = 8.dp,
            focusGradientColors = listOf(Color(0xFFFFFFFF), Color(0xFFCDE2FF)),
            focusGlowPrimary = Color(0xFFFFFFFF),
            focusGlowSecondary = Color(0xFF9AC8FF),
            focusBorderWidth = 3.dp,
            floatingSidebar = true,
            sidebarStartMargin = 10.dp,
            sidebarVerticalMargin = 20.dp,
            sidebarCollapsedRadius = 32.dp,
            sidebarSurfaceColor = Color(0xCC232C3D),
            sidebarSurfaceEndColor = Color(0xC2111622),
            sidebarBorderColor = Color(0x66FFFFFF),
            sidebarActiveStyle = SidebarActiveStyle.GLASS_ORB,
            sidebarActiveShadowAmbient = Color.White,
            sidebarActiveShadowSpot = Color.White,
            sidebarActiveForegroundColor = Color(0xFF0A0E14),
            floatingOsd = true,
            compactTopPill = true,
            osdPanelRadius = 32.dp,
            osdSurfaceColor = Color(0xEB171F2E),
            osdSurfaceEndColor = Color(0xE60C1019),
            osdBorderColor = Color(0x60FFFFFF),
            osdAccentColor = Color(0xFFFFFFFF),
            timelineGradientColors = listOf(Color(0xFFFFFFFF), Color(0xFFD6E9FF)),
            timelineThumbColor = Color(0xFFFFFFFF),
            timelineThumbGlowColor = Color(0xFFFFFFFF),
            timelineTrackHeight = 6.dp,
            osdButtons = OsdButtonColors(
                focusedFill = Color(0xFFF5F8FF),
                largeFill = Color(0x40FFFFFF),
                selectedFill = Color(0x4AFFFFFF),
                activeFill = Color(0x36FFFFFF),
                filledFill = Color(0x32FFFFFF),
                restFill = Color(0x24FFFFFF),
                focusedBorder = Color.White,
                largeBorder = Color(0x88FFFFFF),
                restBorder = Color(0x45FFFFFF),
                focusedIcon = Color(0xFF10141D),
                largeIcon = Color.White,
                restIcon = Color.White,
            ),
        )

        fun of(mode: ThemeMode?): AppSkinSpec = when (mode) {
            ThemeMode.SOLARIS -> Solaris
            ThemeMode.AMBIENT_CHROMA -> AmbientChroma
            ThemeMode.CINEMA_NOIR -> CinemaNoir
            ThemeMode.NEON_HORIZON -> NeonHorizon
            ThemeMode.LIQUID_GLASS -> LiquidGlass
            else -> Classic
        }
    }
}

/** Active visual skin specification across both browse chrome and video player OSD. */
val LocalAppSkin = staticCompositionLocalOf { AppSkinSpec.Classic }

/**
 * Suppresses `compose-focus`'s built-in solid ring while [enabled] is true (so modern skins draw their own
 * concentric gradient border + multi-tone halo via [skinnedArtworkFocus] without a double ring, while keeping
 * TV scale-up growth).
 */
@Composable
fun SkinnedFocusScope(enabled: Boolean, content: @Composable () -> Unit) {
    if (enabled) {
        CompositionLocalProvider(LocalFocusRingColor provides Color.Transparent, content = content)
    } else {
        content()
    }
}

/**
 * Applies focus growth ([focusRing]), modern skin gradient border/glow ([skinCardFocus]) inside the scaled
 * coordinate space, and corner clipping in one consistent order on poster cards.
 */
fun Modifier.skinnedArtworkFocus(
    corner: Shape,
    cornerRadius: Dp,
    skin: AppSkinSpec,
    useSkinBorder: Boolean,
    focused: () -> Boolean,
    glowEnabled: Boolean = true,
): Modifier = this
    .focusRing(corner)
    .then(
        if (useSkinBorder) {
            Modifier.skinCardFocus(
                focused = focused,
                cornerRadius = cornerRadius,
                skin = skin,
                glowEnabled = glowEnabled,
            )
        } else {
            Modifier
        },
    )
    .clip(corner)

/**
 * Draws the active modern skin's multi-tone outer focus halo behind the card and a concentric gradient border
 * overlapping 0.5 dp inward over the poster edge (preventing anti-aliased corner bleed). Backed by a
 * [CacheDrawModifierNode] element with structural equality so recompositions and deferred [focused] reads do not
 * rebuild cached paths or brushes.
 */
fun Modifier.skinCardFocus(
    focused: () -> Boolean,
    cornerRadius: Dp,
    skin: AppSkinSpec,
    glowEnabled: Boolean = true,
): Modifier {
    if (skin.isClassic) return this
    return this then SkinCardFocusElement(
        focused = focused,
        cornerRadius = cornerRadius,
        skin = skin,
        glowEnabled = glowEnabled,
    )
}

private data class SkinCardFocusElement(
    val focused: () -> Boolean,
    val cornerRadius: Dp,
    val skin: AppSkinSpec,
    val glowEnabled: Boolean,
) : ModifierNodeElement<SkinCardFocusNode>() {
    override fun create() = SkinCardFocusNode(focused, cornerRadius, skin, glowEnabled)

    override fun update(node: SkinCardFocusNode) {
        node.update(focused, cornerRadius, skin, glowEnabled)
    }
}

private class SkinCardFocusNode(
    private var focused: () -> Boolean,
    private var cornerRadius: Dp,
    private var skin: AppSkinSpec,
    private var glowEnabled: Boolean,
) : DelegatingNode() {
    private val drawNode: CacheDrawModifierNode = delegate(
        CacheDrawModifierNode {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) {
                return@CacheDrawModifierNode onDrawWithContent { drawContent() }
            }
            val currentSkin = skin
            val baseRadius = cornerRadius.toPx()
            val strokePx = currentSkin.focusBorderWidth.toPx()

            // Layered translucent outer halo sized to stay within focusReach so shelfBottom/clipToNavigation never clip it.
            val haloBrush = if (glowEnabled) {
                Brush.linearGradient(
                    colors = listOf(currentSkin.focusGlowPrimary, currentSkin.focusGlowSecondary),
                    start = Offset.Zero,
                    end = Offset(w, h),
                )
            } else {
                null
            }
            val outset0 = strokePx + 3.5.dp.toPx()
            val outset1 = strokePx + 2.0.dp.toPx()
            val outset2 = strokePx + 0.8.dp.toPx()
            val stroke0 = Stroke(width = 2.0.dp.toPx())
            val stroke1 = Stroke(width = 1.8.dp.toPx())
            val stroke2 = Stroke(width = 1.4.dp.toPx())
            val corner0 = CornerRadius(baseRadius + outset0)
            val corner1 = CornerRadius(baseRadius + outset1)
            val corner2 = CornerRadius(baseRadius + outset2)
            val origin0 = Offset(-outset0, -outset0)
            val origin1 = Offset(-outset1, -outset1)
            val origin2 = Offset(-outset2, -outset2)
            val size0 = Size(w + outset0 * 2, h + outset0 * 2)
            val size1 = Size(w + outset1 * 2, h + outset1 * 2)
            val size2 = Size(w + outset2 * 2, h + outset2 * 2)

            // Concentric gradient border (outer inflated by strokePx, inner deflated 0.5dp for zero seam).
            val overlap = 0.5.dp.toPx()
            val outerR = baseRadius + strokePx
            val innerR = (baseRadius - overlap).coerceAtLeast(0f)
            val ringPath = Path().apply {
                fillType = PathFillType.EvenOdd
                addRoundRect(
                    RoundRect(
                        left = -strokePx,
                        top = -strokePx,
                        right = w + strokePx,
                        bottom = h + strokePx,
                        cornerRadius = CornerRadius(outerR, outerR),
                    ),
                )
                addRoundRect(
                    RoundRect(
                        left = overlap,
                        top = overlap,
                        right = (w - overlap).coerceAtLeast(overlap),
                        bottom = (h - overlap).coerceAtLeast(overlap),
                        cornerRadius = CornerRadius(innerR, innerR),
                    ),
                )
            }
            val borderBrush = Brush.linearGradient(
                colors = currentSkin.focusGradientColors,
                start = Offset(-strokePx, -strokePx),
                end = Offset(w + strokePx, h + strokePx),
            )

            onDrawWithContent {
                if (!focused()) {
                    drawContent()
                    return@onDrawWithContent
                }
                if (haloBrush != null) {
                    drawRoundRect(haloBrush, origin0, size0, corner0, alpha = 0.12f, style = stroke0)
                    drawRoundRect(haloBrush, origin1, size1, corner1, alpha = 0.20f, style = stroke1)
                    drawRoundRect(haloBrush, origin2, size2, corner2, alpha = 0.30f, style = stroke2)
                }
                drawContent()
                drawPath(ringPath, brush = borderBrush)
            }
        },
    )

    fun update(
        focused: () -> Boolean,
        cornerRadius: Dp,
        skin: AppSkinSpec,
        glowEnabled: Boolean,
    ) {
        val cacheChanged = this.cornerRadius != cornerRadius ||
            this.skin != skin ||
            this.glowEnabled != glowEnabled
        val focusChanged = this.focused !== focused
        this.focused = focused
        this.cornerRadius = cornerRadius
        this.skin = skin
        this.glowEnabled = glowEnabled
        if (cacheChanged) {
            drawNode.invalidateDrawCache()
        } else if (focusChanged) {
            drawNode.invalidateDraw()
        }
    }
}

/**
 * Applies the active modern skin's OSD panel container (single-pass pre-composited gradient surface, hairline accent
 * border, rounded corners, and optional elevation shadow skipped when [reducedEffects] is true).
 */
fun Modifier.skinOsdPanel(
    skin: AppSkinSpec,
    shapeOverride: Shape? = null,
    elevated: Boolean = true,
    hdrDarken: Boolean = false,
    reducedEffects: Boolean = false,
): Modifier {
    if (skin.isClassic) return this
    val shape = shapeOverride ?: skin.osdPanelShape
    val brush = skin.osdSurfaceBrush(hdrDarken = hdrDarken, reducedEffects = reducedEffects)
    val borderColor = skin.osdBorderColor ?: Color.White.copy(alpha = 0.16f)
    return this
        .then(if (elevated && !reducedEffects) Modifier.shadow(16.dp, shape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
        .clip(shape)
        .background(brush, shape)
        .border(1.dp, borderColor, shape)
}

/**
 * Draws an optical Liquid Glass overlay directly over poster/thumbnail artwork:
 * - curved reflection crescent oriented along [lightDirection]
 * - diagonal translucent glass sheen and subtle opposite-edge bounce
 * - crisp 1.1 dp inner glass rim catching light along leading and trailing edges
 *
 * Backed by a [CacheDrawModifierNode] element with structural equality so focus moves and recompositions reuse cached
 * geometry and brushes without cache invalidation. Skipped when [reducedEffects] is true. [opacityPercent] (5 to 60,
 * baseline 25) controls overall glass intensity without washing out poster art.
 */
fun Modifier.posterGlassOverlay(
    enabled: Boolean,
    opacityPercent: Int,
    cornerRadius: Dp,
    skin: AppSkinSpec,
    lightDirection: GlassLightDirection = GlassLightDirection.TOP_LEFT,
    focused: () -> Boolean = NeverFocused,
    circular: Boolean = false,
    reducedEffects: Boolean = false,
): Modifier {
    if (!enabled || opacityPercent <= 0 || reducedEffects) return this
    return this then PosterGlassOverlayElement(
        opacityPercent = opacityPercent,
        cornerRadius = cornerRadius,
        skin = skin,
        lightDirection = lightDirection,
        focused = focused,
        circular = circular,
    )
}

private data class PosterGlassOverlayElement(
    val opacityPercent: Int,
    val cornerRadius: Dp,
    val skin: AppSkinSpec,
    val lightDirection: GlassLightDirection,
    val focused: () -> Boolean,
    val circular: Boolean,
) : ModifierNodeElement<PosterGlassOverlayNode>() {
    override fun create() = PosterGlassOverlayNode(
        opacityPercent = opacityPercent,
        cornerRadius = cornerRadius,
        skin = skin,
        lightDirection = lightDirection,
        focused = focused,
        circular = circular,
    )

    override fun update(node: PosterGlassOverlayNode) {
        node.update(
            opacityPercent = opacityPercent,
            cornerRadius = cornerRadius,
            skin = skin,
            lightDirection = lightDirection,
            focused = focused,
            circular = circular,
        )
    }
}

private class PosterGlassOverlayNode(
    private var opacityPercent: Int,
    private var cornerRadius: Dp,
    private var skin: AppSkinSpec,
    private var lightDirection: GlassLightDirection,
    private var focused: () -> Boolean,
    private var circular: Boolean,
) : DelegatingNode() {
    private val drawNode: CacheDrawModifierNode = delegate(
        CacheDrawModifierNode {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) {
                return@CacheDrawModifierNode onDrawWithContent { drawContent() }
            }
            val currentSkin = skin
            val direction = lightDirection
            val isCircular = circular
            val base = (opacityPercent / 100f).coerceIn(0f, 0.65f)
            val focusedStrength = (base * 1.18f).coerceAtMost(0.75f)
            val glassTint = when {
                currentSkin.mode == ThemeMode.LIQUID_GLASS -> Color(0xFFDCEBFF)
                currentSkin.isClassic -> Color.White
                else -> currentSkin.focusGlowSecondary
            }
            val sheenStart: Offset
            val sheenEnd: Offset
            val rimStart: Offset
            val rimEnd: Offset
            when (direction) {
                GlassLightDirection.TOP_LEFT -> {
                    sheenStart = Offset.Zero
                    sheenEnd = Offset(w * 0.92f, h)
                    rimStart = Offset.Zero
                    rimEnd = Offset(w, h)
                }
                GlassLightDirection.TOP_RIGHT -> {
                    sheenStart = Offset(w, 0f)
                    sheenEnd = Offset(w * 0.08f, h)
                    rimStart = Offset(w, 0f)
                    rimEnd = Offset(0f, h)
                }
                GlassLightDirection.BOTTOM_LEFT -> {
                    sheenStart = Offset(0f, h)
                    sheenEnd = Offset(w * 0.92f, 0f)
                    rimStart = Offset(0f, h)
                    rimEnd = Offset(w, 0f)
                }
                GlassLightDirection.BOTTOM_RIGHT -> {
                    sheenStart = Offset(w, h)
                    sheenEnd = Offset(w * 0.08f, 0f)
                    rimStart = Offset(w, h)
                    rimEnd = Offset(0f, 0f)
                }
            }

            fun buildSheen(s: Float) = Brush.linearGradient(
                0.00f to Color.White.copy(alpha = (s * 1.10f).coerceAtMost(0.62f)),
                0.24f to glassTint.copy(alpha = (s * 0.52f).coerceAtMost(0.36f)),
                0.48f to glassTint.copy(alpha = (s * 0.18f).coerceAtMost(0.18f)),
                0.56f to Color.Transparent,
                0.82f to Color.Transparent,
                1.00f to glassTint.copy(alpha = (s * 0.36f).coerceAtMost(0.28f)),
                start = sheenStart,
                end = sheenEnd,
            )

            val curvePath = Path().apply {
                when (direction) {
                    GlassLightDirection.TOP_LEFT -> {
                        moveTo(0f, 0f)
                        lineTo(w, 0f)
                        lineTo(w, h * 0.22f)
                        quadraticTo(w * 0.44f, h * 0.38f, 0f, h * 0.44f)
                        close()
                    }
                    GlassLightDirection.TOP_RIGHT -> {
                        moveTo(0f, 0f)
                        lineTo(w, 0f)
                        lineTo(w, h * 0.44f)
                        quadraticTo(w * 0.56f, h * 0.38f, 0f, h * 0.22f)
                        close()
                    }
                    GlassLightDirection.BOTTOM_LEFT -> {
                        moveTo(0f, h)
                        lineTo(w, h)
                        lineTo(w, h * 0.78f)
                        quadraticTo(w * 0.44f, h * 0.62f, 0f, h * 0.56f)
                        close()
                    }
                    GlassLightDirection.BOTTOM_RIGHT -> {
                        moveTo(0f, h)
                        lineTo(w, h)
                        lineTo(w, h * 0.56f)
                        quadraticTo(w * 0.56f, h * 0.62f, 0f, h * 0.78f)
                        close()
                    }
                }
            }
            val fromBottom = direction == GlassLightDirection.BOTTOM_LEFT || direction == GlassLightDirection.BOTTOM_RIGHT
            val crescentStartY = if (fromBottom) h else 0f
            val crescentEndY = if (fromBottom) h * 0.56f else h * 0.44f
            fun buildCrescent(s: Float) = Brush.verticalGradient(
                0.0f to Color.White.copy(alpha = (s * 0.56f).coerceAtMost(0.38f)),
                0.7f to Color.White.copy(alpha = (s * 0.16f).coerceAtMost(0.14f)),
                1.0f to Color.Transparent,
                startY = crescentStartY,
                endY = crescentEndY,
            )

            val strokePx = 1.1.dp.toPx()
            val inset = strokePx / 2f
            val rimStroke = Stroke(width = strokePx)
            fun buildRim(s: Float) = Brush.linearGradient(
                0.00f to Color.White.copy(alpha = (s * 2.10f).coerceAtMost(0.84f)),
                0.40f to glassTint.copy(alpha = (s * 0.60f).coerceAtMost(0.38f)),
                0.70f to Color.White.copy(alpha = (s * 0.32f).coerceAtMost(0.24f)),
                1.00f to glassTint.copy(alpha = (s * 1.25f).coerceAtMost(0.58f)),
                start = rimStart,
                end = rimEnd,
            )

            val sheenRest = buildSheen(base)
            val crescentRest = buildCrescent(base)
            val rimRest = buildRim(base)
            var sheenFocused: Brush? = null
            var crescentFocused: Brush? = null
            var rimFocused: Brush? = null

            val circleRadius = (minOf(w, h) / 2f - inset).coerceAtLeast(0f)
            val circleCenter = Offset(w / 2f, h / 2f)
            val rectRadius = CornerRadius((cornerRadius.toPx() - inset).coerceAtLeast(0f))
            val rectTopLeft = Offset(inset, inset)
            val rectSize = Size((w - strokePx).coerceAtLeast(0f), (h - strokePx).coerceAtLeast(0f))

            onDrawWithContent {
                drawContent()
                val isFocused = focused()
                val sheen = if (isFocused) (sheenFocused ?: buildSheen(focusedStrength).also { sheenFocused = it }) else sheenRest
                val crescent = if (isFocused) (crescentFocused ?: buildCrescent(focusedStrength).also { crescentFocused = it }) else crescentRest
                val rimBrush = if (isFocused) (rimFocused ?: buildRim(focusedStrength).also { rimFocused = it }) else rimRest
                drawRect(brush = sheen)
                drawPath(path = curvePath, brush = crescent)
                if (isCircular) {
                    drawCircle(brush = rimBrush, radius = circleRadius, center = circleCenter, style = rimStroke)
                } else {
                    drawRoundRect(brush = rimBrush, topLeft = rectTopLeft, size = rectSize, cornerRadius = rectRadius, style = rimStroke)
                }
            }
        },
    )

    fun update(
        opacityPercent: Int,
        cornerRadius: Dp,
        skin: AppSkinSpec,
        lightDirection: GlassLightDirection,
        focused: () -> Boolean,
        circular: Boolean,
    ) {
        val cacheChanged = this.opacityPercent != opacityPercent ||
            this.cornerRadius != cornerRadius ||
            this.skin != skin ||
            this.lightDirection != lightDirection ||
            this.circular != circular
        val focusChanged = this.focused !== focused
        this.opacityPercent = opacityPercent
        this.cornerRadius = cornerRadius
        this.skin = skin
        this.lightDirection = lightDirection
        this.focused = focused
        this.circular = circular
        if (cacheChanged) {
            drawNode.invalidateDrawCache()
        } else if (focusChanged) {
            drawNode.invalidateDraw()
        }
    }
}
