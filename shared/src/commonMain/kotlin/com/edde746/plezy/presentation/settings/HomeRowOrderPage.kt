package com.edde746.plezy.presentation.settings

import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.data.settings.toValue
import com.edde746.plezy.log.Log
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.settings.HomeRowSlot
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One row in Settings → Appearance → Home Screen Order. */
data class HomeRowOrderItem(
    val slot: HomeRowSlot,
    val visible: Boolean,
    val canToggle: Boolean = true,
)

/** Live state of [HomeRowOrderPage]. */
data class HomeRowOrderUiState(
    val rows: List<HomeRowOrderItem> = HomeRowSlot.DEFAULT_ORDER.map { HomeRowOrderItem(it, visible = true) },
    val isCustom: Boolean = false,
)

/**
 * Store for Settings → Appearance → Home Screen Order ([SettingsPageId.HOME_ROW_ORDER]):
 * lets the user reorder Home screen row categories (Continue Watching, Recently Added TV,
 * Recently Added Movies, Watchlist, Other Video Recommendations, Music), toggle their visibility
 * ([AppSettings.showWatchlistOnHome] for Watchlist, [AppSettings.hiddenHomeRows] for the rest)
 * while keeping at least one row visible, and reset to the baseline order.
 */
class HomeRowOrderPage internal constructor(
    private val settings: DeviceSettingsRepository,
    private val hasCatalog: StateFlow<Boolean>,
    parentScope: CoroutineScope,
    private val notifyError: (String) -> Unit = {},
) {
    private val scope = parentScope.childScope()
    private val writeLock = Mutex()
    private val mutableState = MutableStateFlow(HomeRowOrderUiState())
    val state: StateFlow<HomeRowOrderUiState> = mutableState.asStateFlow()

    init {
        scope.launch {
            val keys = listOf(AppSettings.homeRowOrder, AppSettings.hiddenHomeRows, AppSettings.showWatchlistOnHome)
            combine(settings.observe(keys), hasCatalog) { values, catalogAvailable ->
                @Suppress("UNCHECKED_CAST")
                val storedOrder = values[0] as List<String>
                @Suppress("UNCHECKED_CAST")
                val hiddenKeys = values[1] as List<String>
                val showWatchlist = values[2] as Boolean
                val normalized = HomeRowSlot.normalizeOrder(storedOrder)
                val hiddenSet = hiddenKeys.filterTo(HashSet()) { it in KNOWN_NON_WATCHLIST_KEYS }
                val displayedSlots = if (catalogAvailable) normalized else normalized.filterNot { it == HomeRowSlot.WATCHLIST }
                val visibility = displayedSlots.map { slot ->
                    val visible = if (slot == HomeRowSlot.WATCHLIST) showWatchlist else slot.key !in hiddenSet
                    slot to visible
                }
                val visibleCount = visibility.count { it.second }
                val rows = visibility.map { (slot, visible) ->
                    HomeRowOrderItem(slot = slot, visible = visible, canToggle = !visible || visibleCount > 1)
                }
                val isCustom = normalized != HomeRowSlot.DEFAULT_ORDER ||
                    hiddenSet.isNotEmpty() ||
                    (catalogAvailable && !showWatchlist)
                HomeRowOrderUiState(rows = rows, isCustom = isCustom)
            }.collect { mutableState.value = it }
        }
    }

    /** Moves [slot] to [toIndex] in the currently displayed list and persists the full slot order. */
    fun move(slot: HomeRowSlot, toIndex: Int) {
        scope.launch {
            guardedWrite("storing ${AppSettings.homeRowOrder.key}") {
                val catalogAvailable = hasCatalog.value
                val fullOrder = HomeRowSlot.normalizeOrder(settings.value(AppSettings.homeRowOrder)).toMutableList()
                val currentDisplay = if (catalogAvailable) fullOrder else fullOrder.filterNot { it == HomeRowSlot.WATCHLIST }
                val fromDisplay = currentDisplay.indexOf(slot)
                if (fromDisplay < 0) return@guardedWrite
                val clampedTo = toIndex.coerceIn(0, currentDisplay.lastIndex)
                if (fromDisplay == clampedTo) return@guardedWrite

                val targetSlot = currentDisplay[clampedTo]
                val fromFull = fullOrder.indexOf(slot)
                val toFull = fullOrder.indexOf(targetSlot)
                if (fromFull < 0 || toFull < 0) return@guardedWrite
                fullOrder.removeAt(fromFull)
                fullOrder.add(toFull, slot)

                val stored = if (fullOrder == HomeRowSlot.DEFAULT_ORDER) {
                    emptyList()
                } else {
                    fullOrder.map { it.key }.filter(String::isNotBlank).distinct()
                }
                AppSettings.validate(AppSettings.homeRowOrder, stored)
                settings.set(AppSettings.homeRowOrder, stored)
            }
        }
    }

    /**
     * Toggles whether [slot] appears on Home: [HomeRowSlot.WATCHLIST] reads/writes [AppSettings.showWatchlistOnHome]
     * and the remaining slots read/write [AppSettings.hiddenHomeRows]. Refuses to hide the last visible displayed row.
     */
    fun setVisible(slot: HomeRowSlot, visible: Boolean) {
        scope.launch {
            guardedWrite("storing home row visibility") {
                val catalogAvailable = hasCatalog.value
                if (slot == HomeRowSlot.WATCHLIST && !catalogAvailable) return@guardedWrite
                val currentShowWatchlist = settings.value(AppSettings.showWatchlistOnHome)
                val sanitizedHidden = settings.value(AppSettings.hiddenHomeRows)
                    .filter { it.isNotBlank() && it != HomeRowSlot.WATCHLIST.key }
                    .distinct()
                val knownHidden = sanitizedHidden.filterTo(HashSet()) { it in KNOWN_NON_WATCHLIST_KEYS }
                val displayedSlots = if (catalogAvailable) HomeRowSlot.DEFAULT_ORDER else NON_WATCHLIST_SLOTS
                val isVisible: (HomeRowSlot) -> Boolean = { candidate ->
                    if (candidate == HomeRowSlot.WATCHLIST) currentShowWatchlist else candidate.key !in knownHidden
                }
                if (!visible && isVisible(slot) && displayedSlots.count(isVisible) <= 1) {
                    return@guardedWrite
                }

                if (slot == HomeRowSlot.WATCHLIST) {
                    AppSettings.validate(AppSettings.showWatchlistOnHome, visible)
                    settings.set(AppSettings.showWatchlistOnHome, visible)
                } else {
                    val updated = buildList {
                        addAll(sanitizedHidden)
                        if (visible) removeAll { it == slot.key } else if (slot.key !in this) add(slot.key)
                    }.filter { it.isNotBlank() && it != HomeRowSlot.WATCHLIST.key }.distinct()
                    AppSettings.validate(AppSettings.hiddenHomeRows, updated)
                    settings.set(AppSettings.hiddenHomeRows, updated)
                }
            }
        }
    }

    /** Restores default baseline order and visibility for all Home rows atomically. */
    fun resetToDefault() {
        scope.launch {
            guardedWrite("resetting home row order") {
                val emptyOrder = emptyList<String>()
                val emptyHidden = emptyList<String>()
                AppSettings.validate(AppSettings.homeRowOrder, emptyOrder)
                AppSettings.validate(AppSettings.hiddenHomeRows, emptyHidden)
                AppSettings.validate(AppSettings.showWatchlistOnHome, true)
                settings.setAll(
                    AppSettings.homeRowOrder toValue emptyOrder,
                    AppSettings.hiddenHomeRows toValue emptyHidden,
                    AppSettings.showWatchlistOnHome toValue true,
                )
            }
        }
    }

    private suspend fun guardedWrite(what: String, block: suspend () -> Unit) {
        try {
            writeLock.withLock { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, e) { "$what failed" }
            notifyError(T.settings.saveFailed)
        }
    }

    fun release() {
        scope.cancel()
    }

    private companion object {
        const val TAG = "settings"
        val NON_WATCHLIST_SLOTS: List<HomeRowSlot> = HomeRowSlot.DEFAULT_ORDER.filterNot { it == HomeRowSlot.WATCHLIST }
        val KNOWN_NON_WATCHLIST_KEYS: Set<String> = NON_WATCHLIST_SLOTS.mapTo(HashSet()) { it.key }
    }
}
