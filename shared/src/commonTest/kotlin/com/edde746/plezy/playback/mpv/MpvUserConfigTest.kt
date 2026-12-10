package com.edde746.plezy.playback.mpv

import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.log.Log
import dev.edde746.mpv.engine.MpvUserConfig
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The user's mpv.conf as the app gives it to an engine ([MpvStartup.userConfig]): the player's own settings stay out. */
class MpvUserConfigTest {
    private val originalSink = Log.sink
    private val warnings = mutableListOf<String>()

    @BeforeTest
    fun captureLog() {
        Log.sink = Log.Sink { level, _, message, _ -> if (level == Log.Level.WARN) warnings += message }
    }

    @AfterTest
    fun restoreLog() {
        Log.sink = originalSink
    }

    /** The text mpv reads: the `include` an engine sets. */
    private fun MpvUserConfig.mpvText(): String? = options.toMap()["include"]?.removePrefix("memory://")

    @Test
    fun theHdrSettingsAreNeverAppliedFromTheConfig() {
        val text = "hdr-enabled=no\nhdr-tone-mapping=compositor\ntarget-trc=pq\ntarget-prim=bt.2020\n" +
            "target-peak=4000\ntone-mapping=bt.2390\nsub-scale=1.5\n"
        val config = MpvStartup.userConfig(DeviceSettings.DEFAULT.copy(mpvConfigText = text))
        assertEquals("\n\ntarget-trc=pq\ntarget-prim=bt.2020\ntarget-peak=4000\ntone-mapping=bt.2390\nsub-scale=1.5\n", config.mpvText())
        assertEquals(setOf("target-trc", "target-prim", "target-peak", "tone-mapping", "sub-scale"), config.keys)
        assertEquals(2, warnings.size, "$warnings")
        assertTrue(warnings.all { "HDR settings" in it }, "$warnings")
    }
}
