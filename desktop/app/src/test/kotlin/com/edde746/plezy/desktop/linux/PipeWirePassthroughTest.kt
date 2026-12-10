package com.edde746.plezy.desktop.linux

import dev.edde746.mpv.engine.jvm.MPV_PASSTHROUGH_CODECS
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals

class PipeWirePassthroughTest {
    private val hdmi = "alsa_output.pci-0000_01_00.1.hdmi-stereo"
    private val analog = "alsa_output.pci-0000_00_1f.3.analog-stereo"

    /** A graph as `pw-dump` prints it: the default sink, an HDMI sink with passthrough ticked, an analog one, a null sink. */
    private fun graph(defaultSink: String? = hdmi): JsonArray {
        val metadata = defaultSink?.let {
            """{"id": 40, "type": "PipeWire:Interface:Metadata", "props": {"metadata.name": "default"},
               "metadata": [{"subject": 0, "key": "default.audio.sink", "type": "Spa:String:JSON", "value": {"name": "$it"}}]},"""
        }.orEmpty()
        return Json.parseToJsonElement(
            """[
              {"id": 0, "type": "PipeWire:Interface:Core", "info": {"props": {"core.name": "pipewire-0"}}},
              $metadata
              ${sink(hdmi, """["PCM", "AC3", "DTS", "EAC3"]""")},
              ${sink(analog, """["PCM"]""")},
              ${sink("null-sink", null)},
              {"id": 70, "type": "PipeWire:Interface:Node", "info": {"props": {"media.class": "Stream/Output/Audio", "node.name": "Plezy"}}}
            ]""",
        ).jsonArray
    }

    private fun sink(name: String, codecs: String?): String {
        val iec958 = codecs?.let { """, "iec958Codecs": $it""" }.orEmpty()
        return """{"id": ${name.length}, "type": "PipeWire:Interface:Node", "info": {
            "props": {"media.class": "Audio/Sink", "node.name": "$name"},
            "params": {"Props": [{"volume": 1.0, "mute": false$iec958}, {"params": []}]}}}"""
    }

    @Test
    fun theDefaultSinkOffersTheFormatsTickedForIt() {
        assertEquals(listOf("ac3", "eac3", "dts"), PipeWirePassthrough.codecs(graph(), "auto"))
        assertEquals(listOf("ac3", "eac3", "dts"), PipeWirePassthrough.codecs(graph(defaultSink = analog), "pipewire/$hdmi"))
        assertEquals(listOf("ac3", "eac3", "dts"), PipeWirePassthrough.codecs(graph(), "pulse/$hdmi"))
    }

    @Test
    fun aSinkWithoutPassthroughFormatsGetsDecodedAudio() {
        assertEquals(emptyList(), PipeWirePassthrough.codecs(graph(defaultSink = analog), "auto"))
        assertEquals(emptyList(), PipeWirePassthrough.codecs(graph(), "pipewire/$analog"))
        assertEquals(emptyList(), PipeWirePassthrough.codecs(graph(defaultSink = "null-sink"), "auto"))
    }

    @Test
    fun aSinkPipeWireCantNameGetsDecodedAudio() {
        assertEquals(emptyList(), PipeWirePassthrough.codecs(graph(defaultSink = null), "auto"))
        assertEquals(emptyList(), PipeWirePassthrough.codecs(graph(), "pipewire/gone"))
    }

    @Test
    fun outputsPipeWireDoesntDecideOfferEveryFormat() {
        assertEquals(MPV_PASSTHROUGH_CODECS, PipeWirePassthrough.codecs(graph(), "alsa/hdmi:CARD=NVidia,DEV=0"))
        assertEquals(MPV_PASSTHROUGH_CODECS, PipeWirePassthrough.codecs(JsonArray(emptyList()), "auto"))
    }
}
