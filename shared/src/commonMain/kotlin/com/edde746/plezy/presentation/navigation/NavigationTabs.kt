package com.edde746.plezy.presentation.navigation

import com.edde746.plezy.settings.StartupSection

/** Which top-level destinations show, and where the app starts. */
object NavigationTabs {
    /**
     * The destinations the chrome shows, in display order: Live TV only while a connected server has it ([hasLiveTv]),
     * Downloads only on a device that keeps them ([downloads]; never the Apple TV), and offline only Downloads and
     * Settings; Explore only while a catalog source is connected and the Explore tab is on ([hasExplore]).
     */
    fun visible(offline: Boolean, hasExplore: Boolean, hasLiveTv: Boolean, downloads: Boolean): List<TopLevelDestination> =
        TopLevelDestination.entries.filter {
            when {
                offline && it.onlineOnly -> false
                it == TopLevelDestination.LIVE_TV -> hasLiveTv
                it == TopLevelDestination.DOWNLOADS -> downloads
                it == TopLevelDestination.EXPLORE -> hasExplore
                else -> true
            }
        }

    /**
     * What a phone's bar leaves among [visible] to the menu of its last item, the running profile's: Settings always,
     * then, while more than [BAR_PLACES] others show, Downloads and after it Explore.
     */
    fun profileMenuHeld(visible: List<TopLevelDestination>): List<TopLevelDestination> {
        var others = visible.count { it != TopLevelDestination.SETTINGS }
        val held = buildSet {
            add(TopLevelDestination.SETTINGS)
            for (overflow in listOf(TopLevelDestination.DOWNLOADS, TopLevelDestination.EXPLORE)) {
                if (others > BAR_PLACES && overflow in visible) {
                    add(overflow)
                    others--
                }
            }
        }
        return visible.filter { it in held }
    }

    /** The destination to start on among [visible]: the [preferred] one while it shows, otherwise the first. */
    fun startup(visible: List<TopLevelDestination>, preferred: TopLevelDestination?): TopLevelDestination =
        preferred?.takeIf { it in visible } ?: visible.first()

    /** Where the startup section setting opens the app. */
    fun startupOf(section: StartupSection): TopLevelDestination = when (section) {
        StartupSection.DISCOVER -> TopLevelDestination.HOME
        StartupSection.LIBRARIES -> TopLevelDestination.LIBRARIES
        StartupSection.LIVE_TV -> TopLevelDestination.LIVE_TV
        StartupSection.EXPLORE -> TopLevelDestination.EXPLORE
        StartupSection.SEARCH -> TopLevelDestination.SEARCH
    }

    /** The destinations a phone's bar has places for beside the profile's item. */
    private const val BAR_PLACES = 4
}
