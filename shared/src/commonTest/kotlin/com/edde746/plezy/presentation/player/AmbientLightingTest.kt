package com.edde746.plezy.presentation.player

import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.player.FakeShaderFiles.Companion.AMBIENT_SHADER
import dev.edde746.mpv.engine.CustomShader
import dev.edde746.mpv.engine.VideoFit
import dev.edde746.mpv.engine.VideoLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AmbientLightingTest {
    private fun PlayerHarness.option(): PlayerOption? = state.options.firstOrNull { it.id == PlayerOptionId.AMBIENT_LIGHTING }

    private fun PlayerHarness.firstFrame() = engineState { it.copy(loaded = true, playbackRestarts = 1) }

    /** Another file starts loading, and shows its first frame. */
    private fun PlayerHarness.nextFile() {
        engineState { it.copy(playbackRestarts = 0) }
        firstFrame()
    }

    private fun ambientTest(stored: PlayerChoices = PlayerChoices(), picture: PictureChoices = PictureChoices(), body: PlayerHarness.() -> Unit) =
        playerTest(preferences = stored, shaderFiles = FakeShaderFiles(), ambientLighting = true, picture = picture, body = body)

    @Test
    fun theSwitchFollowsTheShadersWhereThePlayerRunsIt() = ambientTest {
        val ids = state.options.map { it.id }
        assertEquals(ids.indexOf(PlayerOptionId.SHADERS) + 1, ids.indexOf(PlayerOptionId.AMBIENT_LIGHTING))
        val option = option()!!
        assertEquals("Ambient lighting", option.label)
        assertEquals(false, option.on)
        assertEquals(PlayerCommand.ToggleAmbientLighting, option.toggle)
    }

    @Test
    fun withoutItThePlayerOffersNoSwitchAndTheToggleDoesNothing() = playerTest(shaderFiles = FakeShaderFiles()) {
        assertNull(option())
        dispatch(PlayerCommand.ToggleAmbientLighting)
        assertEquals(emptyList(), engine.ambientLighting)
    }

    @Test
    fun theStoredSettingComesOnAtTheFirstFrameOnly() = ambientTest(PlayerChoices(ambientLighting = true)) {
        assertEquals(emptyList(), engine.ambientLighting, "nothing before the picture")
        firstFrame()
        assertEquals(listOf<String?>(AMBIENT_SHADER), engine.ambientLighting)
        assertEquals(true, option()?.on)
        dispatch(PlayerCommand.SetVideoFit(VideoFit.COVER))
        assertEquals(null, engine.ambientLighting.last(), "a fit change turns it off")
        assertEquals(true, preferences.choices.value.ambientLighting, "for this player only")
        nextFile()
        assertEquals(null, engine.ambientLighting.last(), "the next file doesn't bring it back")
    }

    /** Ambient lighting is [stored] on, with a fit, a zoom and an imported shader that it turns off; all are read late. */
    private fun slowTest(stored: Boolean = true, body: PlayerHarness.() -> Unit) {
        val custom = CustomShader("custom_mine", "Mine", "mine.glsl")
        playerTest(
            preferences = PlayerChoices(ambientLighting = stored, customShaders = listOf(custom)),
            shaderFiles = FakeShaderFiles(), ambientLighting = true, picture = PictureChoices(VideoFit.COVER, 1.5, custom.id),
            slowPreferences = true, body = body,
        )
    }

    private fun PlayerHarness.assertOnAlone() {
        assertEquals(listOf<String?>(AMBIENT_SHADER), engine.ambientLighting)
        assertEquals(true, option()?.on)
        assertEquals(VideoLayout(VideoFit.CONTAIN, 1.0), engine.layouts.lastOrNull() ?: VideoLayout.DEFAULT)
        assertEquals(emptyList(), engine.shaders.lastOrNull().orEmpty())
    }

    @Test
    fun itComesOnWhateverIsReadBeforeOrAfterTheFirstFrame() {
        val reads = mapOf<String, PlayerHarness.() -> Unit>("frame" to { firstFrame() }, "choices" to { choicesRead() }, "picture" to { pictureRead() })
        for (first in reads.keys) for (second in reads.keys - first) {
            slowTest {
                for (step in listOf(first, second) + (reads.keys - first - second)) reads.getValue(step)()
                assertOnAlone()
            }
        }
    }

    @Test
    fun whatTheViewerPicksWhileTheOptionsAreReadStays() = slowTest {
        firstFrame()
        dispatch(PlayerCommand.SetVideoFit(VideoFit.FILL))
        dispatch(PlayerCommand.SetZoom(1.3))
        pictureRead()
        choicesRead()
        assertEquals(emptyList(), engine.ambientLighting)
        assertEquals(VideoLayout(VideoFit.FILL, 1.3), engine.layouts.last())
    }

    @Test
    fun aZoomPutBackWhileTheOptionsAreReadStaysToo() = slowTest(stored = false) {
        dispatch(PlayerCommand.SetZoom(1.3))
        dispatch(PlayerCommand.ResetZoom)
        pictureRead()
        assertEquals(VideoLayout(VideoFit.COVER, 1.0), engine.layouts.last())
    }

    @Test
    fun aShaderPickedBeforeTheSettingIsReadStoresItOff() = slowTest {
        firstFrame()
        dispatch(PlayerCommand.SetZoom(1.3))
        dispatch(PlayerCommand.SetShaderPreset("anime4k_fast_modeA"))
        choicesRead()
        pictureRead()
        assertEquals(emptyList(), engine.ambientLighting)
        assertEquals(false, preferences.choices.value.ambientLighting)
        assertEquals(1, engine.shaders.size, "the picked shader alone ran")
    }

    @Test
    fun turnedOnBeforeTheImportedShadersAreReadItStaysAlone() = slowTest(stored = false) {
        pictureRead()
        firstFrame()
        dispatch(PlayerCommand.ToggleAmbientLighting)
        choicesRead()
        assertOnAlone()
    }

    @Test
    fun readInPictureInPictureItComesOnAfterIt() = slowTest {
        pictureRead()
        firstFrame()
        store.onPictureInPictureChanged(true)
        choicesRead()
        assertEquals(emptyList(), engine.ambientLighting)
        store.onPictureInPictureChanged(false)
        advance(kotlin.time.Duration.ZERO)
        assertOnAlone()
    }

    @Test
    fun aFitPickedInPictureInPictureKeepsItOffAfterIt() = ambientTest(PlayerChoices(ambientLighting = true)) {
        firstFrame()
        store.onPictureInPictureChanged(true)
        dispatch(PlayerCommand.SetVideoFit(VideoFit.COVER))
        store.onPictureInPictureChanged(false)
        advance(kotlin.time.Duration.ZERO)
        assertEquals(null, engine.ambientLighting.last())
        assertEquals(VideoFit.COVER, engine.layouts.last().fit)
    }

    @Test
    fun theNextTitlesStoredPictureLeavesItAlone() = ambientTest(PlayerChoices(ambientLighting = true)) {
        fun title(id: String) = MediaItem(id = id, backend = BackendKind.PLEX, kind = MediaKind.MOVIE, title = id)
        keepPicture(title("two")) { PictureChoices(VideoFit.COVER, 1.5, "nvscaler") }
        sessionInfo { it.copy(item = title("one")) }
        firstFrame()
        sessionInfo { it.copy(item = title("two")) }
        assertOnAlone()
    }

    @Test
    fun theToggleIsKeptAndTurnsTheShaderOffAndThePictureBackToFit() =
        ambientTest(picture = PictureChoices(fit = VideoFit.FILL, shaderPreset = "nvscaler")) {
            firstFrame()
            dispatch(PlayerCommand.SetZoom(1.5))
            dispatch(PlayerCommand.ToggleAmbientLighting)
            assertEquals(AMBIENT_SHADER, engine.ambientLighting.last())
            assertEquals(true, preferences.choices.value.ambientLighting)
            assertEquals(emptyList(), engine.shaders.last(), "no shader before it")
            assertEquals(VideoLayout(VideoFit.CONTAIN, 1.0), engine.layouts.last())
            assertEquals(PictureChoices(VideoFit.FILL, 1.5, "nvscaler"), preferences.kept(), "the shader, the fit and the zoom stay kept")
            assertEquals(VideoLayout(VideoFit.CONTAIN, 1.0), engine.layouts.last(), "the stored change of ambient lighting leaves the fit")

            dispatch(PlayerCommand.ToggleAmbientLighting)
            assertEquals(null, engine.ambientLighting.last())
            assertEquals(false, preferences.choices.value.ambientLighting)
        }

    @Test
    fun aShaderTurnsItOffForGood() = ambientTest(PlayerChoices(ambientLighting = true)) {
        firstFrame()
        dispatch(PlayerCommand.SetShaderPreset("anime4k_fast_modeA"))
        assertEquals(null, engine.ambientLighting.last())
        assertEquals(false, preferences.choices.value.ambientLighting)
    }

    @Test
    fun choosingNoShaderLeavesItOn() = ambientTest(PlayerChoices(ambientLighting = true)) {
        firstFrame()
        dispatch(PlayerCommand.SetShaderPreset("none"))
        assertEquals(AMBIENT_SHADER, engine.ambientLighting.last())
    }

    @Test
    fun pictureInPictureShowsNoBarsAndItComesBackAfter() = ambientTest(PlayerChoices(ambientLighting = true)) {
        firstFrame()
        store.onPictureInPictureChanged(true)
        advance(kotlin.time.Duration.ZERO)
        assertEquals(null, engine.ambientLighting.last())
        store.onPictureInPictureChanged(false)
        advance(kotlin.time.Duration.ZERO)
        assertEquals(AMBIENT_SHADER, engine.ambientLighting.last())
        assertEquals(true, preferences.choices.value.ambientLighting)
    }
}
