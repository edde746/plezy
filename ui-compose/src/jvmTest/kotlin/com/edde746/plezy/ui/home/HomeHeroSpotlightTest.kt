package com.edde746.plezy.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import com.edde746.plezy.image.Artwork
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.browse.HubUi
import com.edde746.plezy.presentation.browse.LoadState
import com.edde746.plezy.presentation.home.HomeUiState
import com.edde746.plezy.presentation.home.LibraryShortcutUi
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.app.LaunchFocusTest.TestPlatform
import com.edde746.plezy.ui.app.LocalPlezyPlatform
import com.edde746.plezy.ui.components.ClearLogoTitle
import com.edde746.plezy.ui.components.PlezyChip
import com.edde746.plezy.ui.image.SizedArtwork
import com.edde746.plezy.ui.movieCard
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.edde746.focus.rememberFocus
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * TV Home Hero Spotlight layout, ClearLogo preference handling, and Continue Watching loading skeleton gating.
 */
@OptIn(ExperimentalTestApi::class)
class HomeHeroSpotlightTest {
    private val requestedImages = ConcurrentHashMap.newKeySet<String>()

    @AfterTest
    fun resetImages() {
        SingletonImageLoader.reset()
        requestedImages.clear()
    }

    private fun recordImages() {
        val recorder = object : Interceptor {
            override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                val data = chain.request.data
                if (data is SizedArtwork) requestedImages.add(data.artwork.path)
                return ErrorResult(null, chain.request, IllegalStateException("no images load in these tests"))
            }
        }
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(PlatformContext.INSTANCE).components { add(recorder) }.build())
    }

    @Test
    fun homeHeroInfoWithClearLogoDisabledRendersPlainTitleWithoutFetchingLogo() = runComposeUiTest {
        recordImages()
        val logoUrl = "https://art.test/hero-logo.png"
        val card = movieCard("m1", "Arrival").copy(logo = Artwork.fixed(logoUrl))

        setContent {
            PlezyTheme {
                CompositionLocalProvider(
                    LocalAppearance provides Appearance.of(AppearanceSettings(showClearLogo = false), FormFactor.TV, supporterUnlocked = false),
                ) {
                    Box(Modifier.size(600.dp, 240.dp)) {
                        HomeHeroInfo(card = { card })
                    }
                }
            }
        }
        waitForIdle()
        assertFalse(logoUrl in requestedImages)
    }

    @Test
    fun clearLogoTitleWithShowClearLogoFalseShowsFallbackTextAndSkipsFetch() = runComposeUiTest {
        recordImages()
        val logoUrl = "https://art.test/hero-logo.png"

        setContent {
            PlezyTheme {
                ClearLogoTitle(
                    logo = Artwork.fixed(logoUrl),
                    showClearLogo = false,
                    width = 320.dp,
                    height = 66.dp,
                ) {
                    Text("Arrival")
                }
            }
        }
        waitForIdle()
        onNodeWithText("Arrival").assertExists()
        assertFalse(logoUrl in requestedImages)
    }

    @Test
    fun homeHeroInfoWithClearLogoEnabledFetchesLogo() = runComposeUiTest {
        recordImages()
        val logoUrl = "https://art.test/hero-logo.png"
        val card = movieCard("m1", "Arrival").copy(logo = Artwork.fixed(logoUrl))

        setContent {
            PlezyTheme {
                CompositionLocalProvider(
                    LocalAppearance provides Appearance.of(AppearanceSettings(showClearLogo = true), FormFactor.TV, supporterUnlocked = false),
                ) {
                    Box(Modifier.size(600.dp, 240.dp)) {
                        HomeHeroInfo(card = { card })
                    }
                }
            }
        }
        waitUntil { logoUrl in requestedImages }
        assertTrue(logoUrl in requestedImages)
    }

    @Test
    fun shortcutsAndHeroInfoNeverOverlapOn960dpTvLayout() = runComposeUiTest {
        val bounds = ConcurrentHashMap<String, Rect>()
        val probe = LayoutProbe { name, rect ->
            if (rect == null) bounds.remove(name) else bounds[name] = rect
        }
        val libraries = listOf(
            LibraryShortcutUi("a/movies", "Movies", null, MediaKind.MOVIE, BackendKind.PLEX),
            LibraryShortcutUi("a/shows", "TV Shows", null, MediaKind.SHOW, BackendKind.PLEX),
            LibraryShortcutUi("a/music", "Music", null, MediaKind.ARTIST, BackendKind.PLEX),
        )
        val state = HomeUiState(
            load = LoadState.CONTENT,
            continueWatching = null,
            hubs = listOf(HubUi("recent", "Recently Added", listOf(movieCard("m1", "Arrival")), CardShape.POSTER)),
            hubsLoading = false,
            error = null,
            libraries = libraries,
        )

        setContent {
            CompositionLocalProvider(
                LocalPlezyPlatform provides TestPlatform(FormFactor.TV),
                LocalLayoutProbe provides probe,
            ) {
                TvFrame {
                    HomeContent(
                        state = state,
                        actions = HomeActions(
                            open = { _, _ -> },
                            menu = { _, _ -> },
                            viewAll = {},
                            refresh = {},
                            retry = {},
                            messageShown = {},
                            openLibrary = {},
                        ),
                    ) { memory, below, modifier ->
                        ShortcutRow(memory, shortcutKey("watchTogether"), below, modifier) {
                            item { PlezyChip("Watch Together", false, {}, Modifier.rememberFocus(memory, shortcutKey("watchTogether"))) }
                            libraryChips(libraries, memory) {}
                            item { PlezyChip("Refresh", false, {}, Modifier.rememberFocus(memory, shortcutKey("refresh"))) }
                        }
                    }
                }
            }
        }
        waitForIdle()

        val shortcutsRect = assertNotNull(bounds["home.shortcuts"])
        val heroRect = assertNotNull(bounds["home.hero.info"])
        assertTrue(
            shortcutsRect.bottom <= heroRect.top + 0.5f,
            "Expected shortcuts ($shortcutsRect) to sit above hero info ($heroRect) without overlap",
        )
    }

    @Test
    fun continueWatchingLoadingShelfIsGatedByShowContinueWatchingLoading() = runComposeUiTest {
        var showCwLoading by mutableStateOf(false)

        setContent {
            CompositionLocalProvider(LocalPlezyPlatform provides TestPlatform(FormFactor.TV)) {
                TvFrame {
                    val state = HomeUiState(
                        load = LoadState.LOADING,
                        continueWatching = null,
                        hubs = emptyList(),
                        hubsLoading = false,
                        error = null,
                        showContinueWatchingLoading = showCwLoading,
                    )
                    HomeContent(
                        state = state,
                        actions = HomeActions(
                            open = { _, _ -> },
                            menu = { _, _ -> },
                            viewAll = {},
                            refresh = {},
                            retry = {},
                            messageShown = {},
                            openLibrary = {},
                        ),
                    )
                }
            }
        }
        waitForIdle()
        assertEquals(0, onAllNodesWithText(T.discover.continueWatching).fetchSemanticsNodes().size)

        showCwLoading = true
        waitForIdle()
        assertEquals(1, onAllNodesWithText(T.discover.continueWatching).fetchSemanticsNodes().size)
    }
}
