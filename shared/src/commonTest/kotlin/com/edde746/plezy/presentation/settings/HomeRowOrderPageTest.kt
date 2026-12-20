package com.edde746.plezy.presentation.settings

import com.edde746.plezy.data.db.Device_setting
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.HomeRowSlot
import com.edde746.plezy.strings.T
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeRowOrderPageTest {
    @Test
    fun defaultsMatchBaselineAndSupportMoveHideSyncAndReset() = runTest {
        val fixture = settingsFixture()
        fixture.session.hasCatalog.value = true
        val store = fixture.stores.homeRowOrder()
        runCurrent()

        assertEquals(HomeRowSlot.DEFAULT_ORDER, store.state.value.rows.map { it.slot })
        assertTrue(store.state.value.rows.all { it.visible && it.canToggle })
        assertFalse(store.state.value.isCustom)

        // Move Watchlist to slot 1 (right under Continue Watching).
        store.move(HomeRowSlot.WATCHLIST, 1)
        runCurrent()
        assertEquals(
            listOf(
                HomeRowSlot.CONTINUE_WATCHING,
                HomeRowSlot.WATCHLIST,
                HomeRowSlot.RECENTLY_ADDED_TV,
                HomeRowSlot.RECENTLY_ADDED_MOVIES,
                HomeRowSlot.OTHER_VIDEO,
                HomeRowSlot.MUSIC,
            ),
            store.state.value.rows.map { it.slot },
        )
        assertTrue(store.state.value.isCustom)

        // Hiding Watchlist syncs with AppSettings.showWatchlistOnHome without adding watchlist to hiddenHomeRows.
        store.setVisible(HomeRowSlot.WATCHLIST, false)
        store.setVisible(HomeRowSlot.MUSIC, false)
        runCurrent()
        assertFalse(fixture.data.deviceSettings.value(AppSettings.showWatchlistOnHome))
        assertEquals(listOf(HomeRowSlot.MUSIC.key), fixture.data.deviceSettings.value(AppSettings.hiddenHomeRows))
        assertFalse(store.state.value.rows.first { it.slot == HomeRowSlot.WATCHLIST }.visible)
        assertFalse(store.state.value.rows.first { it.slot == HomeRowSlot.MUSIC }.visible)

        // Reset restores default order and visibility atomically.
        store.resetToDefault()
        runCurrent()
        assertEquals(HomeRowSlot.DEFAULT_ORDER, store.state.value.rows.map { it.slot })
        assertTrue(store.state.value.rows.all { it.visible && it.canToggle })
        assertTrue(fixture.data.deviceSettings.value(AppSettings.showWatchlistOnHome))
        assertEquals(emptyList(), fixture.data.deviceSettings.value(AppSettings.hiddenHomeRows))
        assertFalse(store.state.value.isCustom)

        store.release()
        fixture.checkFailures()
    }

    @Test
    fun withoutCatalogWatchlistSlotIsOmittedAndOtherSlotsMoveAndHideCleanly() = runTest {
        val fixture = settingsFixture()
        fixture.session.hasCatalog.value = false
        fixture.data.deviceSettings.set(AppSettings.showWatchlistOnHome, false)
        val store = fixture.stores.homeRowOrder()
        runCurrent()

        val expectedNoCatalog = HomeRowSlot.DEFAULT_ORDER.filterNot { it == HomeRowSlot.WATCHLIST }
        assertEquals(expectedNoCatalog, store.state.value.rows.map { it.slot })
        // With no catalog, showWatchlistOnHome = false does not mark the page custom.
        assertFalse(store.state.value.isCustom)

        store.move(HomeRowSlot.MUSIC, 0)
        runCurrent()
        assertEquals(HomeRowSlot.MUSIC, store.state.value.rows.first().slot)
        assertTrue(store.state.value.isCustom)

        // Attempting to toggle WATCHLIST when hasCatalog is false is a no-op.
        store.setVisible(HomeRowSlot.WATCHLIST, true)
        runCurrent()
        assertFalse(fixture.data.deviceSettings.value(AppSettings.showWatchlistOnHome))

        store.release()
        fixture.checkFailures()
    }

    @Test
    fun duplicateBlankUnknownAndLegacyWatchlistStoredKeysNormalizeWithoutCrashing() = runTest {
        val fixture = settingsFixture()
        fixture.session.hasCatalog.value = true
        // Seed corrupted/legacy rows directly into SQLite bypassing DeviceSettingsRepository.set.
        fixture.data.db.write {
            q.deviceSettingQueries.upsert(
                Device_setting(
                    AppSettings.homeRowOrder.key,
                    """["", "music", "unknown_future", "music", "continue_watching"]""",
                ),
            )
            q.deviceSettingQueries.upsert(
                Device_setting(
                    AppSettings.hiddenHomeRows.key,
                    """["watchlist", "", "music", "music", "unknown_future"]""",
                ),
            )
        }
        val store = fixture.stores.homeRowOrder()
        runCurrent()

        // Duplicate/unknown/blank entries are normalized; legacy "watchlist" in hidden_home_rows does not hide Watchlist.
        assertEquals(HomeRowSlot.MUSIC, store.state.value.rows.first().slot)
        assertTrue(store.state.value.rows.first { it.slot == HomeRowSlot.WATCHLIST }.visible)
        assertFalse(store.state.value.rows.first { it.slot == HomeRowSlot.MUSIC }.visible)
        assertTrue(store.state.value.isCustom)

        // Subsequent writes sanitize and validate cleanly.
        store.setVisible(HomeRowSlot.OTHER_VIDEO, false)
        runCurrent()
        assertEquals(
            listOf(HomeRowSlot.MUSIC.key, "unknown_future", HomeRowSlot.OTHER_VIDEO.key),
            fixture.data.deviceSettings.value(AppSettings.hiddenHomeRows),
        )
        assertFalse(store.state.value.rows.first { it.slot == HomeRowSlot.OTHER_VIDEO }.visible)

        store.release()
        fixture.checkFailures()
    }

    @Test
    fun refusesToHideTheLastVisibleHomeRow() = runTest {
        val fixture = settingsFixture()
        fixture.session.hasCatalog.value = false
        val store = fixture.stores.homeRowOrder()
        runCurrent()

        val slots = HomeRowSlot.DEFAULT_ORDER.filterNot { it == HomeRowSlot.WATCHLIST }
        for (slot in slots.drop(1)) {
            store.setVisible(slot, false)
        }
        runCurrent()

        val lastVisible = store.state.value.rows.first { it.slot == slots.first() }
        assertTrue(lastVisible.visible)
        assertFalse(lastVisible.canToggle)
        assertTrue(store.state.value.rows.filterNot { it.slot == slots.first() }.all { !it.visible && it.canToggle })

        // Trying to hide the final remaining row is rejected.
        store.setVisible(slots.first(), false)
        runCurrent()
        assertTrue(store.state.value.rows.first { it.slot == slots.first() }.visible)
        assertFalse(slots.first().key in fixture.data.deviceSettings.value(AppSettings.hiddenHomeRows))

        store.release()
        fixture.checkFailures()
    }

    @Test
    fun databaseWriteFailureNotifiesErrorWithoutCrashing() = runTest {
        val fixture = settingsFixture()
        fixture.session.hasCatalog.value = true
        val store = fixture.stores.homeRowOrder()
        runCurrent()

        fixture.failWrites(AppSettings.homeRowOrder.key)
        store.move(HomeRowSlot.MUSIC, 0)
        runCurrent()
        assertEquals(listOf(T.settings.saveFailed), fixture.session.notices)

        fixture.failWrites(AppSettings.hiddenHomeRows.key)
        store.setVisible(HomeRowSlot.MUSIC, false)
        runCurrent()
        assertEquals(listOf(T.settings.saveFailed, T.settings.saveFailed), fixture.session.notices)

        store.release()
        fixture.checkFailures()
    }
}
