package com.edde746.plezy.desktop.linux

import com.edde746.plezy.log.Log
import dev.edde746.mpv.engine.jvm.MPV_PASSTHROUGH_CODECS
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * What the PipeWire sink mpv plays to takes undecoded, for the Passthrough setting on Linux. mpv's PipeWire output
 * sends a bitstream as an IEC958 stream, which WirePlumber links only to a sink whose IEC958 codecs name its format
 * (the passthrough formats ticked for the output in the desktop's sound settings, the sink's `iec958Codecs`).
 * Anywhere else the stream errors ("no target node available") and mpv reopens it with the same bitstream until the
 * audio gives up, the video playing on silent: mpv decodes only a format the output refuses at its open. So
 * passthrough offers the formats the sink lists, read from `pw-dump`.
 *
 * Every format where PipeWire doesn't decide ([MPV_PASSTHROUGH_CODECS]): no `pw-dump`, a graph with no
 * sink (where mpv's PipeWire output steps aside too) or an output mpv opens itself (`alsa/…`); PulseAudio and ALSA
 * refuse a format at the open.
 */
internal object PipeWirePassthrough {
    /** The formats [audioDevice] (an `audio-device` name, "auto" for the default sink) takes undecoded. */
    fun codecs(audioDevice: String): List<String> {
        val dump = dump() ?: return MPV_PASSTHROUGH_CODECS
        return codecs(Json.parseToJsonElement(dump) as JsonArray, audioDevice)
            .also { Log.i(TAG) { "passthrough on $audioDevice: ${it.ifEmpty { listOf("none") }.joinToString(",")}" } }
    }

    /** [codecs] from `pw-dump`'s graph [dump]. */
    internal fun codecs(dump: JsonArray, audioDevice: String): List<String> {
        val objects = dump.filterIsInstance<JsonObject>()
        val sinks = objects.filter { it.type == NODE && it.props?.string("media.class") == "Audio/Sink" }
        if (sinks.isEmpty()) return MPV_PASSTHROUGH_CODECS
        val name = when {
            audioDevice == "auto" -> objects.firstNotNullOfOrNull(::defaultSink)
            audioDevice.startsWith("pipewire/") || audioDevice.startsWith("pulse/") -> audioDevice.substringAfter('/')
            else -> return MPV_PASSTHROUGH_CODECS
        }
        val sink = sinks.firstOrNull { it.props?.string("node.name") == name } ?: return emptyList()
        val props = (sink.info?.get("params") as? JsonObject)?.get("Props") as? JsonArray
        val listed = props.orEmpty().filterIsInstance<JsonObject>()
            .flatMap { (it["iec958Codecs"] as? JsonArray).orEmpty() }
            .mapNotNull { (it as? JsonPrimitive)?.content }
            .toSet()
        return MPV_PASSTHROUGH_CODECS.filter { IEC958_NAMES[it] in listed }
    }

    /** The default sink's node name, from the `default` metadata's `default.audio.sink` ({"name": …}). */
    private fun defaultSink(o: JsonObject): String? {
        if (o.type != METADATA || o.props?.string("metadata.name") != "default") return null
        val entry = (o["metadata"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .firstOrNull { it.string("key") == "default.audio.sink" } ?: return null
        return (entry["value"] as? JsonObject)?.string("name")
    }

    /** `pw-dump`'s output; null where it can't run or fails (no PipeWire or no tools), logged. */
    private fun dump(): String? {
        val out = Files.createTempFile("plezy-pw-dump", ".json")
        try {
            val process = try {
                ProcessBuilder("pw-dump").redirectOutput(out.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            } catch (e: IOException) {
                Log.i(TAG) { "no pw-dump (${e.message}): passthrough offers every format" }
                return null
            }
            if (!process.waitFor(DUMP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                Log.w(TAG) { "pw-dump took over $DUMP_TIMEOUT_SECONDS s: passthrough offers every format" }
                return null
            }
            if (process.exitValue() != 0) {
                Log.i(TAG) { "pw-dump exited with ${process.exitValue()}: passthrough offers every format" }
                return null
            }
            return Files.readString(out)
        } finally {
            Files.deleteIfExists(out)
        }
    }

    private val JsonObject.type get() = string("type")
    private val JsonObject.info get() = this["info"] as? JsonObject
    private val JsonObject.props get() = (info?.get("props") ?: this["props"]) as? JsonObject
    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private const val TAG = "passthrough"
    private const val NODE = "PipeWire:Interface:Node"
    private const val METADATA = "PipeWire:Interface:Metadata"
    private const val DUMP_TIMEOUT_SECONDS = 2L

    /** PipeWire's IEC958 codec names (`spa_type_audio_iec958_codec`) by `audio-spdif`'s. */
    private val IEC958_NAMES = mapOf("ac3" to "AC3", "eac3" to "EAC3", "dts" to "DTS", "dts-hd" to "DTS-HD", "truehd" to "TrueHD")
}
