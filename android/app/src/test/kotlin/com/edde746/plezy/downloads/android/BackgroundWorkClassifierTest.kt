package com.edde746.plezy.downloads.android

import com.edde746.plezy.downloads.BackgroundSettingsTarget
import com.edde746.plezy.downloads.BackgroundWorkReason
import com.edde746.plezy.downloads.BackgroundWorkStatus
import com.edde746.plezy.downloads.BackgroundWorkVerdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackgroundWorkClassifierTest {
    private fun verdictFor(signals: BackgroundWorkSignals) = BackgroundWorkClassifier.status(signals).verdict

    @Test
    fun unknownSignalsAreTreatedAsHealthy() {
        val signals = BackgroundWorkSignals()

        assertEquals(emptyList(), BackgroundWorkClassifier.reasons(signals))
        assertEquals(BackgroundWorkVerdict.OK, verdictFor(signals))
    }

    @Test
    fun anUnrestrictedDeviceIsHealthy() {
        val signals = BackgroundWorkSignals(
            backgroundRestricted = false,
            standbyBucket = 10,
            notificationsEnabled = true,
            downloadChannelBlocked = false,
            dataSaverRestricted = false,
            ignoringBatteryOptimizations = false,
        )

        assertEquals(emptyList(), BackgroundWorkClassifier.reasons(signals))
        assertEquals(BackgroundWorkVerdict.OK, verdictFor(signals))
    }

    @Test
    fun aMissingBatteryWhitelistAloneNeverWarns() {
        val signals = BackgroundWorkSignals(backgroundRestricted = false, standbyBucket = 20, notificationsEnabled = true, ignoringBatteryOptimizations = false)

        assertEquals(BackgroundWorkVerdict.OK, verdictFor(signals))
    }

    @Test
    fun theRareBucketIsNotRestricted() {
        for (bucket in listOf(10, 20, 30, 40)) assertFalse(BackgroundWorkClassifier.isRestrictedBucket(bucket))

        assertEquals(BackgroundWorkVerdict.OK, verdictFor(BackgroundWorkSignals(standbyBucket = 40, notificationsEnabled = true)))
    }

    @Test
    fun theRestrictedAndNeverBucketsBlock() {
        for (bucket in listOf(BackgroundWorkClassifier.BUCKET_RESTRICTED, BackgroundWorkClassifier.BUCKET_NEVER)) {
            assertTrue(BackgroundWorkClassifier.isRestrictedBucket(bucket))
            val signals = BackgroundWorkSignals(standbyBucket = bucket, notificationsEnabled = true)
            assertEquals(listOf(BackgroundWorkReason.STANDBY_RESTRICTED), BackgroundWorkClassifier.reasons(signals))
            assertEquals(BackgroundWorkVerdict.BLOCKED, verdictFor(signals))
        }
    }

    @Test
    fun aBackgroundRestrictionBlocksAndLeadsTheReasons() {
        val signals = BackgroundWorkSignals(
            backgroundRestricted = true,
            standbyBucket = BackgroundWorkClassifier.BUCKET_RESTRICTED,
            notificationsEnabled = true,
            downloadChannelBlocked = false,
        )

        assertEquals(
            listOf(BackgroundWorkReason.BACKGROUND_RESTRICTED, BackgroundWorkReason.STANDBY_RESTRICTED),
            BackgroundWorkClassifier.reasons(signals),
        )
        assertEquals(BackgroundWorkVerdict.BLOCKED, verdictFor(signals))
    }

    @Test
    fun disabledNotificationsBlockOnAndroid13AndNewer() {
        val signals = BackgroundWorkSignals(sdkInt = 33, backgroundRestricted = false, notificationsEnabled = false)

        assertEquals(listOf(BackgroundWorkReason.NOTIFICATIONS_DISABLED), BackgroundWorkClassifier.reasons(signals))
        assertEquals(BackgroundWorkVerdict.BLOCKED, verdictFor(signals))
    }

    @Test
    fun disabledNotificationsOnlyDegradeBeforeAndroid13() {
        assertEquals(
            BackgroundWorkVerdict.DEGRADED,
            verdictFor(BackgroundWorkSignals(sdkInt = 32, backgroundRestricted = false, notificationsEnabled = false)),
        )
    }

    @Test
    fun aMutedDownloadChannelIsDegraded() {
        val signals = BackgroundWorkSignals(notificationsEnabled = true, downloadChannelBlocked = true)

        assertEquals(listOf(BackgroundWorkReason.DOWNLOAD_CHANNEL_BLOCKED), BackgroundWorkClassifier.reasons(signals))
        assertEquals(BackgroundWorkVerdict.DEGRADED, verdictFor(signals))
    }

    @Test
    fun appWideNotificationDenialSupersedesTheChannelReason() {
        val signals = BackgroundWorkSignals(sdkInt = 33, notificationsEnabled = false, downloadChannelBlocked = true)

        assertEquals(listOf(BackgroundWorkReason.NOTIFICATIONS_DISABLED), BackgroundWorkClassifier.reasons(signals))
        assertEquals(BackgroundWorkVerdict.BLOCKED, verdictFor(signals))
    }

    @Test
    fun anAbsentChannelIsNotAFault() {
        assertEquals(BackgroundWorkVerdict.OK, verdictFor(BackgroundWorkSignals(notificationsEnabled = true, downloadChannelBlocked = null)))
    }

    @Test
    fun dataSaverOnlyDegrades() {
        val signals = BackgroundWorkSignals(backgroundRestricted = false, standbyBucket = 20, notificationsEnabled = true, dataSaverRestricted = true)

        assertEquals(listOf(BackgroundWorkReason.DATA_SAVER), BackgroundWorkClassifier.reasons(signals))
        assertEquals(BackgroundWorkVerdict.DEGRADED, verdictFor(signals))
    }

    @Test
    fun aBlockingReasonOutranksDataSaver() {
        assertEquals(BackgroundWorkVerdict.BLOCKED, verdictFor(BackgroundWorkSignals(backgroundRestricted = true, dataSaverRestricted = true)))
    }

    @Test
    fun theStatusCarriesVerdictReasonsAndRawSignals() {
        val status = BackgroundWorkClassifier.status(
            BackgroundWorkSignals(
                sdkInt = 33,
                backgroundRestricted = true,
                standbyBucket = BackgroundWorkClassifier.BUCKET_RESTRICTED,
                notificationsEnabled = false,
                downloadChannelBlocked = true,
                dataSaverRestricted = false,
                ignoringBatteryOptimizations = false,
            ),
        )

        val reasons = listOf(BackgroundWorkReason.BACKGROUND_RESTRICTED, BackgroundWorkReason.STANDBY_RESTRICTED, BackgroundWorkReason.NOTIFICATIONS_DISABLED)
        assertEquals(BackgroundWorkStatus(BackgroundWorkVerdict.BLOCKED, reasons, BackgroundWorkClassifier.BUCKET_RESTRICTED, false, probed = true), status)
    }

    @Test
    fun everyTargetFallsBackToTheAppDetailsPage() {
        for (target in BackgroundSettingsTarget.entries) {
            val last = BackgroundSettingsIntents.specsFor(target, "com.edde746.plezy", 35).last()
            assertEquals("android.settings.APPLICATION_DETAILS_SETTINGS", last.action)
            assertEquals("package:com.edde746.plezy", last.data)
        }
    }

    @Test
    fun theNotificationChannelTargetAddressesTheDownloadsChannel() {
        val first = BackgroundSettingsIntents.specsFor(BackgroundSettingsTarget.NOTIFICATION_CHANNEL, "com.edde746.plezy", 35).first()

        assertEquals("android.settings.CHANNEL_NOTIFICATION_SETTINGS", first.action)
        assertEquals("com.edde746.plezy", first.stringExtras["android.provider.extra.APP_PACKAGE"])
        assertEquals(DownloadNotifications.CHANNEL, first.stringExtras["android.provider.extra.CHANNEL_ID"])
    }

    @Test
    fun theAppNotificationTargetNeedsNoExistingChannel() {
        val first = BackgroundSettingsIntents.specsFor(BackgroundSettingsTarget.APP_NOTIFICATIONS, "com.edde746.plezy", 35).first()

        assertEquals("android.settings.APP_NOTIFICATION_SETTINGS", first.action)
        assertEquals("com.edde746.plezy", first.stringExtras["android.provider.extra.APP_PACKAGE"])
        assertNull(first.stringExtras["android.provider.extra.CHANNEL_ID"])
    }

    @Test
    fun preOreoNotificationRemediesFallBackToAppDetails() {
        for (target in listOf(BackgroundSettingsTarget.APP_NOTIFICATIONS, BackgroundSettingsTarget.NOTIFICATION_CHANNEL)) {
            val first = BackgroundSettingsIntents.specsFor(target, "com.edde746.plezy", 25).first()
            assertEquals("android.settings.APPLICATION_DETAILS_SETTINGS", first.action)
            assertEquals("package:com.edde746.plezy", first.data)
        }
    }
}
