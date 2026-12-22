package com.edde746.plezy.downloads

import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.strings.T
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadProgressTest {
    private fun downloading(progress: Int, speed: Double) = DownloadProgress("srv:1", DownloadedMediaStatus.DOWNLOADING, progress = progress, speed = speed)

    @Test
    fun theRowsPercentAndSpeedReadInEnglish() {
        assertEquals("42% - 2.3 MB/s", downloading(42, 2.3 * 1024 * 1024).progressLine)
        assertEquals("512 B/s", downloading(0, 512.0).speedFormatted)
    }

    @Test
    fun theRowsPercentAndSpeedReadInTheInterfaceLanguage() {
        try {
            T.locale = "de"
            assertEquals("42\u00a0% - 2,3 MB/s", downloading(42, 2.3 * 1024 * 1024).progressLine)
            T.locale = "ru"
            assertEquals("1,5 КБ/с", downloading(0, 1.5 * 1024).speedFormatted)
        } finally {
            T.locale = "en"
        }
    }

    @Test
    fun theRowsLineEndsInTheMinutesLeftRoundedUp() {
        val download = downloading(50, 1024.0).copy(downloadedBytes = 61 * 1024, totalBytes = 122 * 1024)

        assertEquals("50% - 1.0 KB/s - 2 min left", download.progressLine)
        assertEquals("50% - 1.0 KB/s - 1 min left", download.copy(downloadedBytes = 121 * 1024).progressLine)
    }

    @Test
    fun theRowsLineLeavesOutTheTimeWhileTheSizeOrSpeedIsUnknown() {
        val download = downloading(50, 1024.0).copy(downloadedBytes = 1024)

        assertEquals("50% - 1.0 KB/s", download.progressLine)
        assertEquals("50% - 0 B/s", download.copy(totalBytes = 2048, speed = 0.0).progressLine)
    }
}
