package com.edde746.plezy.ui.focus

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.ui.adaptive.LocalWindowLayout
import com.edde746.plezy.ui.image.LocalArtworkDisplay
import com.edde746.plezy.ui.theme.LocalAppSkin
import com.edde746.plezy.ui.theme.LocalPlezyColors
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.theme.PlezyDimens
import dev.edde746.focus.FocusLook
import dev.edde746.focus.KeyboardOnSelect
import dev.edde746.focus.LocalFocusRingColor
import dev.edde746.focus.PrimaryInput

/*
 * Plezy's side of kmp-kit's compose-focus (dev.edde746.focus): how focus looks in its themes and layouts, the input a
 * form factor is used with, and its text fields' keyboard on TV.
 */

/**
 * How focus looks with the [LocalPlezyDimens] and [LocalPlezyColors] in effect: [PlezyDimens.focusRing] wide in the
 * content colour (the text's, never the accent), growing on TV ([PlezyDimens.posterFocusScale],
 * [PlezyDimens.controlFocusScale]), a chip's inset ring in the colour on the focus fill; the reduced effects tier
 * ([com.edde746.plezy.ui.image.ArtworkDisplay.reduced]) snaps instead of animating each frame of the growth. Provided
 * wherever the dimens or the colours change ([com.edde746.plezy.ui.adaptive.AdaptiveLayout],
 * [com.edde746.plezy.ui.theme.ColorsTheme]).
 */
@Composable
@ReadOnlyComposable
internal fun plezyFocusLook(): FocusLook {
    val dimens = LocalPlezyDimens.current
    val modernSkin = !LocalAppSkin.current.isClassic
    return FocusLook(
        ring = dimens.focusRing,
        artworkScale = dimens.posterFocusScale,
        controlScale = dimens.controlFocusScale,
        ringColor = if (modernSkin) LocalFocusRingColor else LocalContentColor,
        insetRingColor = LocalPlezyColors.current.onFocusFill(dimens.focusGrows),
        animate = !LocalArtworkDisplay.current.reduced,
    )
}

/** What a [formFactor] is used with: a remote on TV, touch on phones and tablets, a pointer on the desktop. */
internal fun primaryInputOf(formFactor: FormFactor): PrimaryInput = when (formFactor) {
    FormFactor.TV -> PrimaryInput.Remote
    FormFactor.HANDHELD -> PrimaryInput.Touch
    FormFactor.DESKTOP -> PrimaryInput.Pointer
}

/** The most a focused element grows on each side on TV (compose-focus's own bound). */
private val MaxFocusGrowth = 8.dp

/** The gap between a control's edge and its ring (compose-focus's). */
private val RingGap = 2.dp

/**
 * How far a focused element's indication reaches beyond its bounds at most (the TV growth, then a control's outside
 * ring): the room to keep between the element and its neighbours or a clipping ancestor, so nothing covers or cuts it.
 * [FocusLook.reach] for these dimens.
 */
val PlezyDimens.focusReach: Dp get() = (if (focusGrows) MaxFocusGrowth else 0.dp) + RingGap + focusRing

/** The focus moves of the arrow keys and a D-pad. */
internal val DirectionalMoves = setOf(FocusDirection.Left, FocusDirection.Right, FocusDirection.Up, FocusDirection.Down)

/**
 * Whether this is the desktop app (Windows, Linux), whatever its layout (TV mode too). The desktop's window runs the
 * system's back as Escape goes down ([com.edde746.plezy.ui.components.backOnKeyUp]).
 */
internal expect val desktopApp: Boolean

/**
 * A text field's [KeyboardOnSelect]: on a TV layout the field waits for Select before the on-screen keyboard comes up,
 * where such a keyboard types ([LocalKeyboardWaitsForSelect]); elsewhere, a desktop in TV mode included, the field is
 * always editable.
 */
@Composable
fun rememberKeyboardOnSelect(): KeyboardOnSelect = dev.edde746.focus.rememberKeyboardOnSelect(
    waitsForSelect = LocalWindowLayout.current.formFactor == FormFactor.TV && LocalKeyboardWaitsForSelect.current,
)

/**
 * Whether a TV layout's text fields wait for Select ([rememberKeyboardOnSelect]): where an on-screen keyboard types, so
 * not on a desktop. Tests of the Android TV's fields provide true.
 */
internal val LocalKeyboardWaitsForSelect = staticCompositionLocalOf { !desktopApp }
