package com.edde746.plezy.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ScrollState
import kotlin.test.Test
import kotlin.test.assertEquals

/** A screen drawn under the status bar keeps its state (its scroll) when the room there comes or goes (the sign-in line). */
@OptIn(ExperimentalTestApi::class)
class UnderStatusBarTest {
    @Test
    fun theRoomGoingKeepsTheScreensScroll() = runComposeUiTest {
        var room by mutableStateOf(24.dp)
        lateinit var scroll: ScrollState
        setContent {
            CompositionLocalProvider(LocalStatusBarRoom provides room) {
                Box(Modifier.fillMaxSize()) {
                    UnderStatusBar {
                        scroll = rememberScrollState()
                        Column(Modifier.fillMaxSize().verticalScroll(scroll)) { Box(Modifier.height(4000.dp)) }
                    }
                }
            }
        }
        runOnIdle { kotlinx.coroutines.runBlocking { scroll.scrollTo(300) } }
        room = 0.dp
        waitForIdle()
        assertEquals(300, scroll.value, "scrolled after the room went")
        room = 24.dp
        waitForIdle()
        assertEquals(300, scroll.value, "scrolled after the room came back")
    }
}
