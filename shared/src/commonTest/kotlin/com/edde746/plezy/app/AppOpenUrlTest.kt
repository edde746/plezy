package com.edde746.plezy.app

import com.edde746.plezy.presentation.browse.MenuMessage
import com.edde746.plezy.strings.T
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** A web link the app opens outside itself: a device with nothing to open it says so. */
class AppOpenUrlTest {
    @Test
    fun `a link nothing on the device opens says so`() = runTest {
        val app = AppSession(testGraph(), FakeAppPlatform(opensUrls = false))
        app.openUrl("https://plezy.app")
        runCurrent()
        assertEquals(MenuMessage(T.explore.detail.linkUnavailable, isError = true), app.notice.value)
        app.close()
    }

    @Test
    fun `a link that opened says nothing`() = runTest {
        val platform = FakeAppPlatform()
        val app = AppSession(testGraph(), platform)
        app.openUrl("https://plezy.app")
        runCurrent()
        assertEquals(listOf("https://plezy.app"), platform.opened.toList())
        assertNull(app.notice.value)
        app.close()
    }
}
