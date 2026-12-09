package com.edde746.plezy.playback.mpv

import com.edde746.plezy.data.settings.DeviceSettings
import com.edde746.plezy.log.Log
import com.edde746.plezy.playback.HardwareDecoder
import com.edde746.plezy.playback.LoadRequest
import com.edde746.plezy.playback.PlaybackOptions
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The user's mpv.conf for an engine: mpv reads the text itself, and the app learns which names its default section
 * sets, so a line there wins over every kind of app write.
 */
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

    private val hdrConfig = "hdr-enabled=no\nhdr-tone-mapping=compositor\ntarget-trc=pq\ntarget-prim=bt.2020\n" +
        "target-peak=4000\ntone-mapping=bt.2390\nsub-scale=1.5\n"

    @Test
    fun theHdrSettingsAreNeverAppliedFromTheConfig() {
        val config = MpvUserConfig.of(hdrConfig, linuxPlane = false)
        assertEquals("\n\ntarget-trc=pq\ntarget-prim=bt.2020\ntarget-peak=4000\ntone-mapping=bt.2390\nsub-scale=1.5\n", config.mpvText())
        assertEquals(setOf("target-trc", "target-prim", "target-peak", "tone-mapping", "sub-scale"), config.keys)
        assertEquals(2, warnings.size, "$warnings")
        assertTrue(warnings.all { "HDR settings" in it }, "$warnings")
    }

    @Test
    fun aLineUnderAnOlderSubtitleNameKeepsItsValue() {
        val config = MpvUserConfig.of("sub-border-size=0.2\nsub-shadow-color='#20000000'\nsub-border-color=#FF0000\n", linuxPlane = false)
        assertFalse(config.appWrites("sub-outline-size"))
        assertFalse(config.appWrites("sub-back-color"))
        assertFalse(config.appWrites("sub-outline-color"))
        assertEquals("0.2", config["sub-outline-size"])
        assertEquals("#20000000", config["sub-back-color"])
        assertEquals(emptyMap(), config.yielding(mapOf("sub-outline-size" to "3", "sub-back-color" to "#000000")))
    }

    @Test
    fun onTheLinuxPlaneTheVideoOutputAndHdrStayWithThePlane() {
        val config = MpvUserConfig.of(hdrConfig + "vo=gpu-next\n[HDR]\ngpu-api=vulkan\n", linuxPlane = true)
        assertEquals("\n\n\n\n\n\nsub-scale=1.5\n\n[HDR]\n\n", config.mpvText())
        assertEquals(8, warnings.size, "$warnings")
    }

    /**
     * A profile's options apply only while mpv applies the profile, and a `profile-cond` needs mpv's conditional
     * profiles script, which the engines otherwise leave off: it comes on ahead of the config, and the whole text,
     * sections and all, reaches mpv.
     */
    @Test
    fun aProfileStaysAProfileAndItsConditionTurnsOnConditionalProfiles() {
        val text = "deband=no\ndeband-iterations=4\n\n[Deband]\nprofile-cond=p[\"video-params/pixelformat\"] == \"yuv420p\"\n" +
            "profile-restore=copy\ndeband=yes\n"
        val config = MpvUserConfig.of(text, linuxPlane = false)
        assertEquals(listOf("load-auto-profiles" to "yes", "include" to "memory://$text"), config.options)
        assertEquals("no", config["deband"])
        assertEquals(setOf("deband", "deband-iterations"), config.keys)
        assertTrue(config.appWrites("profile-restore"))
    }

    @Test
    fun aProfileWithoutAConditionLeavesConditionalProfilesOff() {
        val text = "[anime]\nsub-scale=1.2\n[default]\nsub-pos=90\n"
        val config = MpvUserConfig.of(text, linuxPlane = false)
        assertEquals(listOf("include" to "memory://$text"), config.options)
        assertEquals(setOf("sub-pos"), config.keys, "the default section again after [default]")
    }

    /** Flags, `--` names, inline comments and mpv's quoting, read as mpv's config parser reads them. */
    @Test
    fun flagsCommentsAndQuotesReadAsMpvReadsThem() {
        val config = MpvUserConfig.of(
            "interpolation\nno-sub-visibility\n--hwdec=auto\ndeband-iterations=4 # strong\nsub-font='A # B'  # quoted\n" +
                "sub-color=\"#FFFF00\"\nscript-opts=%5%a=b#c\n  # indented comment\r\nvolume-max = 150\r\n",
            linuxPlane = false,
        )
        assertEquals("yes", config["interpolation"])
        assertEquals("no", config["sub-visibility"])
        assertEquals("auto", config["hwdec"])
        assertEquals("4", config["deband-iterations"])
        assertEquals("A # B", config["sub-font"])
        assertEquals("#FFFF00", config["sub-color"])
        assertEquals("a=b#c", config["script-opts"])
        assertEquals("150", config["volume-max"])
    }

    /** Every repeated list line reaches mpv, which appends each: `glsl-shader`, mpv's command-line form, among them. */
    @Test
    fun repeatedShaderLinesAllReachMpv() {
        val text = "glsl-shader=\"C:\\mpv\\shaders\\nnedi3-nns32-win8x4.hook\"\nglsl-shader=~~/shaders/FSRCNNX.glsl\n"
        assertEquals(text, MpvUserConfig.of(text, linuxPlane = false).mpvText())
    }

    @Test
    fun aConfigOfCommentsAloneSetsNothing() {
        val config = MpvUserConfig.of("# deband=yes\n\n   \n", linuxPlane = false)
        assertEquals(emptyList(), config.options)
        assertNull(config["deband"])
        assertEquals(emptyList(), MpvUserConfig.of("", linuxPlane = false).options)
    }

    /**
     * An engine's writes in their order: its startup options, then the config's default section as mpv applies it,
     * then each later write through its helper ([MpvUserConfig.appWrites]): a file's values, its decoding, the HDR
     * surface, `volume-max`. Each name the config sets ends with its value; the file's own title and start still change.
     */
    @Test
    fun theUsersLineWinsOverEveryKindOfAppWrite() {
        val config = MpvUserConfig.of(
            "msg-level=all=v\ncache-pause-wait=5\nnetwork-timeout=7\ntarget-trc=hlg\nvolume-max=150\nstart=10\n",
            linuxPlane = false,
        )
        val mpv = linkedMapOf<String, String>()
        fun appSet(name: String, value: String) {
            if (config.appWrites(name)) mpv[name] = value
        }
        for ((name, value) in MpvStartup.properties(DeviceSettings.DEFAULT, desktop = true)) mpv[name] = value
        for (name in config.keys) mpv[name] = config[name]!!
        val request = LoadRequest(url = "http://srv/video.mkv", options = PlaybackOptions.of(DeviceSettings.DEFAULT, HardwareDecoder.LINUX), title = "Film", startSeconds = 30.0)
        for ((name, value) in MpvLoad.fileProperties(request)) appSet(name, value)
        for ((name, value) in MpvLoad.hdrSurfaceOptions("smpte2084", displayTakesHdr = true, hdrOutput = true)) appSet(name, value)
        appSet("volume-max", "130")

        assertEquals("all=v", mpv["msg-level"], "startup")
        assertEquals("5", mpv["cache-pause-wait"], "per file")
        assertEquals("7", mpv["network-timeout"], "per file, network")
        assertEquals("hlg", mpv["target-trc"], "HDR surface")
        assertEquals("bt2020-pq", mpv["android-surface-colorspace"], "the HDR surface's other values still go")
        assertEquals("150", mpv["volume-max"], "volume-max")
        assertEquals("30.000", mpv["start"], "the file's start is its own")
        assertEquals("Film", mpv["force-media-title"])
        assertEquals(mapOf("demuxer-lavf-format" to ""), config.yielding(mapOf("cache-pause-wait" to "1", "demuxer-lavf-format" to "")))
    }

    /** The per-file decoder operating rate and frame-drop policy are app writes: a mpv.conf line pins each. */
    @Test
    fun aUserLinePinsTheDecoderOperatingRateAndFramedrop() {
        val pinned = MpvUserConfig.of("hwdec-mediacodec-operating-rate=120\nframedrop=no\n", linuxPlane = false)
        assertFalse(pinned.appWrites("hwdec-mediacodec-operating-rate"))
        assertFalse(pinned.appWrites("framedrop"))
        assertEquals("120", pinned["hwdec-mediacodec-operating-rate"])

        val unset = MpvUserConfig.of("", linuxPlane = false)
        assertTrue(unset.appWrites("hwdec-mediacodec-operating-rate"))
        assertTrue(unset.appWrites("framedrop"))
    }

    @Test
    fun aDecoderOptionsLineWinsPerKeyAndTheAppKeysItDoesNotNameStay() {
        fun effective(options: String) = options.split(',').associate { it.substringBefore('=') to it.substringAfter('=') }
        val config = MpvUserConfig.of("vd-lavc-o=threads=2,async=0\n", linuxPlane = false)
        assertEquals(
            mapOf("ndk_codec" to "0", "async" to "0", "priority" to "0", "dolby_vision" to "0", "threads" to "2"),
            effective(config.decoderOptions("ndk_codec=0,async=1,priority=0,dolby_vision=0")),
        )
        assertEquals("ndk_codec=0", MpvUserConfig.of("vd-lavc-o=  \n", linuxPlane = false).decoderOptions("ndk_codec=0"))
        assertEquals("threads=2", MpvUserConfig.of("vd-lavc-o=threads=2", linuxPlane = false).decoderOptions(""))
    }
}
