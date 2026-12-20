package com.edde746.plezy.ui.player

import androidx.compose.ui.input.key.KeyEvent
import com.edde746.plezy.input.InputKey
import com.edde746.plezy.input.KeySource

// The desktop's keys come from its keyboard.
internal actual fun KeyEvent.inputSource(): KeySource = KeySource.KEYBOARD

internal actual fun KeyEvent.platformInputKey(): InputKey? = null
