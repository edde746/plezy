package com.edde746.plezy.presentation.downloads

import com.edde746.plezy.data.testData
import com.edde746.plezy.downloads.BackgroundSettingsTarget
import com.edde746.plezy.downloads.BackgroundWorkDiagnosticsService
import com.edde746.plezy.downloads.BackgroundWorkProbe
import com.edde746.plezy.downloads.BackgroundWorkReason
import com.edde746.plezy.downloads.BackgroundWorkStatus
import com.edde746.plezy.downloads.BackgroundWorkVerdict
import com.edde746.plezy.downloads.DownloadStallDetector
import com.edde746.plezy.downloads.FakeBackgroundWorkProbe
import com.edde746.plezy.downloads.activity
import com.edde746.plezy.downloads.blocked
import com.edde746.plezy.downloads.diagnostics
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.strings.T
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class BackgroundDownloadWarningTest {
    private val probe = FakeBackgroundWorkProbe()
    private val settings = testData().deviceSettings
    private val texts = T.downloads.backgroundWarning

    private fun TestScope.warning(
        service: BackgroundWorkDiagnosticsService,
        permission: suspend () -> Unit = {},
        openUrl: suspend (String) -> Boolean = { true },
    ) = BackgroundDownloadWarning(service, settings, { permission() }, openUrl, backgroundScope)

    private suspend fun BackgroundDownloadWarning.awaitDialog() = state.first { it.dialog != null }.dialog!!

    @Test
    fun requestsTheNotificationPermissionBeforeProbingRestrictions() = runTest {
        val events = mutableListOf<String>()
        val recording = object : BackgroundWorkProbe by probe {
            override suspend fun backgroundWorkStatus(): BackgroundWorkStatus {
                events += "probe"
                return probe.status
            }
        }
        val warning = warning(diagnostics(recording), permission = { events += "permission" })

        assertTrue(warning.confirmBeforeDownload())
        assertEquals(listOf("permission", "probe"), events)
    }

    @Test
    fun downloadAnywayAcknowledgesTheWarningAndProceeds() = runTest {
        probe.status = blocked(BackgroundWorkReason.NOTIFICATIONS_DISABLED)
        val warning = warning(diagnostics(probe))

        val result = async { warning.confirmBeforeDownload() }
        val dialog = warning.awaitDialog()
        assertEquals(texts.dialogTitle, dialog.title)
        assertEquals(texts.dialogDownloadAnyway, dialog.dismissLabel)
        warning.proceed()

        assertTrue(result.await())
        assertTrue(settings.value(AppSettings.backgroundDownloadWarningAck))
    }

    @Test
    fun theFixActionOpensSettingsAndCancelsTheDownload() = runTest {
        probe.status = blocked(BackgroundWorkReason.BACKGROUND_RESTRICTED)
        val warning = warning(diagnostics(probe))

        val result = async { warning.confirmBeforeDownload() }
        assertEquals(texts.dialogFixFirst, warning.awaitDialog().fixLabel)
        warning.fix()

        assertFalse(result.await())
        assertEquals(listOf(BackgroundSettingsTarget.APP_DETAILS), probe.openedTargets)
    }

    @Test
    fun notificationDenialOpensAppNotificationSettingsWithoutNeedingAChannel() = runTest {
        probe.status = blocked(BackgroundWorkReason.NOTIFICATIONS_DISABLED)
        val warning = warning(diagnostics(probe))

        val result = async { warning.confirmBeforeDownload() }
        warning.awaitDialog()
        warning.fix()

        assertFalse(result.await())
        assertEquals(listOf(BackgroundSettingsTarget.APP_NOTIFICATIONS), probe.openedTargets)
    }

    @Test
    fun openingTheOemRemedyClearsStaleEmpiricalEvidence() = runTest {
        val detector = DownloadStallDetector(observationsToConfirm = 1, minimumBackgroundGap = Duration.ZERO)
        val at = Instant.parse("2026-01-01T00:00:00Z")
        detector.onPaused(activity(), at)
        detector.evaluate(detector.captureResumed(activity(), at + 1.hours), true)
        val service = diagnostics(probe, stallDetector = detector)
        service.refresh()
        val warning = warning(service)

        warning.showDetails()
        assertEquals(texts.openSettings, warning.awaitDialog().fixLabel)
        warning.fix()
        warning.state.first { it.dialog == null }

        assertFalse(detector.isStalled)
        assertTrue(service.status.value.reasons.isEmpty())
    }

    @Test
    fun acknowledgedWarningsStillRequestThePermissionButSkipTheProbe() = runTest {
        settings.set(AppSettings.backgroundDownloadWarningAck, true)
        var permissionRequests = 0
        val warning = warning(diagnostics(probe), permission = { permissionRequests++ })

        assertTrue(warning.confirmBeforeDownload())
        assertEquals(1, permissionRequests)
        assertTrue(probe.calls.isEmpty())
    }

    @Test
    fun aBlockedStatusShowsTheBannerOnlyWhileDownloadsArePending() = runTest {
        probe.status = blocked(BackgroundWorkReason.BACKGROUND_RESTRICTED)
        val service = diagnostics(probe)
        val status = service.refresh()
        val warning = warning(service)

        assertEquals(texts.bannerBlocked, warning.banner(status, hasPendingDownloads = true)?.text)
        assertNull(warning.banner(status, hasPendingDownloads = false))
    }

    @Test
    fun dataSaverUsesTheDegradedBannerAndDialogCopy() = runTest {
        probe.status = BackgroundWorkStatus(BackgroundWorkVerdict.DEGRADED, listOf(BackgroundWorkReason.DATA_SAVER), probed = true)
        val service = diagnostics(probe)
        val status = service.refresh()
        val warning = warning(service)

        val banner = assertNotNull(warning.banner(status, hasPendingDownloads = true))
        assertEquals(texts.bannerDegraded, banner.text)
        assertFalse(banner.blocked)

        warning.showDetails()
        val dialog = warning.awaitDialog()
        assertEquals(texts.sheetTitleDegraded, dialog.title)
        assertEquals(listOf(texts.reasonDataSaver), dialog.reasons)
    }

    @Test
    fun anUnavailableHelpLinkSaysSoAndCloseStillProceeds() = runTest {
        probe.status = blocked(BackgroundWorkReason.BACKGROUND_RESTRICTED)
        val service = diagnostics(probe)
        service.refresh()
        val warning = warning(service, openUrl = { false })

        warning.showDetails()
        warning.awaitDialog()
        warning.openHelp()

        assertEquals(texts.linkUnavailable, warning.state.first { it.message != null }.message)
        assertNotNull(warning.state.value.dialog)
        warning.proceed()
        assertNull(warning.state.value.dialog)
    }

    @Test
    fun unsupportedDevicesSkipBothWarningSurfaces() = runTest {
        var permissionRequests = 0
        val service = diagnostics(probe = null)
        val warning = warning(service, permission = { permissionRequests++ })

        assertTrue(warning.confirmBeforeDownload())
        assertEquals(0, permissionRequests)
        val status = service.status.value.withReason(BackgroundWorkReason.BACKGROUND_RESTRICTED)
        assertNull(warning.banner(status, hasPendingDownloads = true))
    }

    @Test
    fun aRecheckProbesAgainAndPublishesTheNewVerdict() = runTest {
        val warning = warning(diagnostics(probe))
        assertTrue(warning.supported)
        assertFalse(warning.status.value.probed)

        assertTrue(warning.recheck().isHealthy)
        assertTrue(warning.status.value.probed)

        probe.status = blocked(BackgroundWorkReason.BACKGROUND_RESTRICTED)
        assertTrue(warning.recheck().isBlocked)
        assertTrue(warning.status.value.isBlocked)
        assertEquals(2, probe.calls.count { it == "backgroundWorkStatus" })
    }
}
