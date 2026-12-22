package com.edde746.plezy.desktop.harness

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/** The control the test report names as focused while a menu's popup keeps a focus of its own over the window's. */
class TestReportFocusTest {
    private val report = TestReport(Path.of("report.jsonl"))

    /** The popup's entry leaves (a page opened in the menu): the control under it still has the window's focus. */
    @Test
    fun aMenusFocusGoneLeavesTheFocusOfTheControlThatOpenedIt() {
        report.probe.focus("chip", true)
        report.probe.focus("entry", true)
        assertEquals("entry", report.focused)
        report.probe.focus("entry", false)
        assertEquals("chip", report.focused)
        report.probe.focus("chip", false)
        assertEquals(null, report.focused)
    }
}
