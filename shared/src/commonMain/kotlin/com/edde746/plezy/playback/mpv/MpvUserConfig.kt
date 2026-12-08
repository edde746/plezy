package com.edde746.plezy.playback.mpv

import com.edde746.plezy.log.Log
import com.edde746.plezy.settings.AppSettings

/**
 * The user's mpv.conf ([AppSettings.mpvConfigText]) for one video engine. mpv reads it itself, as it reads a config
 * file: the engine sets [options] after its own startup options and before `mpv_initialize`, so profiles,
 * `profile-cond`, flags, inline comments, quoting and repeated list options all work as in mpv. Every write the engine
 * makes after that (a file's values, decoding, subtitle styling, `volume-max`, the HDR output) goes through one helper
 * per engine that asks [appWrites], so an option the config sets keeps its value over the app's.
 *
 * Some names stay with the app; their lines are left out of what mpv reads, each with a warning naming why:
 * - `hdr-enabled` and `hdr-tone-mapping`, everywhere: the player's HDR settings, not mpv options.
 * - On the Linux video plane, also `vo`, `gpu-context` and `gpu-api` (embedded video renders through `vo=libmpv`; a
 *   windowed vo would open a window of its own and leave the plane without a picture), and `target-trc`,
 *   `target-prim`, `target-peak` and `tone-mapping`, which the plane sets from the HDR settings and keeps track of.
 */
class MpvUserConfig private constructor(
    /**
     * The options an engine sets after its own, before `mpv_initialize` and before a test run's: the config as an
     * `include` mpv reads from memory, and ahead of it the conditional profiles' script (`load-auto-profiles`) when a
     * profile has a `profile-cond`. None for an empty config.
     */
    val options: List<Pair<String, String>>,
    /** The values the config's default section gives, as mpv reads them, a later line's over an earlier one's. */
    private val values: Map<String, String>,
) {
    /** The names the config's default section sets; a profile's own options apply only while mpv applies it. */
    val keys: Set<String> get() = values.keys

    /** The value the config's default section gives [name]; null when it sets none. */
    operator fun get(name: String): String? = values[name]

    /** Whether the engine's own write of [name] goes: the config doesn't set it, or it is the file's own ([FILE_OWNED]). */
    fun appWrites(name: String): Boolean = name !in values || name in FILE_OWNED

    /** [writes] without the names the config keeps ([appWrites]). */
    fun yielding(writes: Map<String, String>): Map<String, String> = if (values.isEmpty()) writes else writes.filterKeys(::appWrites)

    /**
     * mpv's `vd-lavc-o` ([DECODER_OPTIONS]) from the engine's own decoder options [app] and the config's: the config's
     * text after the app's, so FFmpeg, which keeps a key's last value, takes the config's for a key it names and keeps
     * every app key it doesn't. An engine that writes its own decoder options writes this instead, after [options].
     */
    fun decoderOptions(app: String): String =
        listOf(app, this[DECODER_OPTIONS].orEmpty().trim()).filter { it.isNotEmpty() }.joinToString(",")

    companion object {
        /** The decoder's AVOptions, one list an engine's own keys and the config's share ([decoderOptions]). */
        const val DECODER_OPTIONS = "vd-lavc-o"

        /** Not mpv options: the player's HDR settings. */
        val APP_SETTINGS: Set<String> = setOf("hdr-enabled", "hdr-tone-mapping")

        /** The Linux video plane's video output. */
        val PLANE_OUTPUT: Set<String> = setOf("vo", "gpu-context", "gpu-api")

        /** The Linux video plane's HDR output, set from the HDR settings. */
        val PLANE_HDR: Set<String> = setOf("target-trc", "target-prim", "target-peak", "tone-mapping")

        /** Each file's own values: where it starts, its title, the server's headers; the config doesn't hold them. */
        val FILE_OWNED: Set<String> = setOf("start", "force-media-title", "http-header-fields")

        /** The config [text] for an engine; [linuxPlane]: it shows video on the Linux video plane. */
        fun of(text: String, linuxPlane: Boolean): MpvUserConfig {
            val values = linkedMapOf<String, String>()
            var conditional = false
            var defaultSection = true
            var anyLine = false
            val read = text.removePrefix(BOM).split('\n').map { raw ->
                when (val line = readLine(raw)) {
                    null -> raw
                    is ConfigLine.Section -> {
                        defaultSection = line.name == DEFAULT_PROFILE
                        anyLine = true
                        raw
                    }
                    is ConfigLine.Option -> {
                        val reason = when {
                            line.name in APP_SETTINGS -> "it is the player's HDR setting, not an mpv option: set it in the player's HDR settings"
                            linuxPlane && line.name in PLANE_OUTPUT ->
                                "the app owns the video output here (embedded video is vo=libmpv); a windowed vo such as gpu-next " +
                                    "can't show inside the app, so compute shaders such as ArtCNN can't run embedded either"
                            linuxPlane && line.name in PLANE_HDR -> "the video plane owns it: set it in the player's HDR settings"
                            else -> null
                        }
                        if (reason != null) {
                            Log.w(TAG) { "mpv.conf line ${raw.trim()} skipped: $reason" }
                            // Blank, so mpv's messages keep naming the config's own line numbers.
                            return@map ""
                        }
                        anyLine = true
                        if (!defaultSection && line.name == "profile-cond") conditional = true
                        if (defaultSection) values[ALIASES[line.name] ?: line.name] = line.value
                        raw
                    }
                }
            }
            val options = if (!anyLine) {
                emptyList()
            } else {
                listOfNotNull(
                    if (conditional) "load-auto-profiles" to "yes" else null,
                    "include" to "memory://" + read.joinToString("\n"),
                )
            }
            return MpvUserConfig(options, values)
        }

        /** One line of the config as mpv's parser reads it (its `m_config_parse`). */
        private sealed interface ConfigLine {
            /** `[name]`: the lines after it are the profile [name]'s, or the default section's again for `default`. */
            data class Section(val name: String) : ConfigLine

            /** An option and its value; a flag without `=` is `yes`, its `no-` form `no`. */
            data class Option(val name: String, val value: String) : ConfigLine
        }

        /** [raw] as mpv reads it; null for a blank or comment line, and for one mpv refuses. */
        private fun readLine(raw: String): ConfigLine? {
            val line = raw.trimEnd('\r').trimStart()
            if (line.isEmpty() || line.startsWith('#')) return null
            if (line.startsWith('[')) {
                val end = line.indexOf(']')
                if (end < 0 || !isBlankOrComment(line.substring(end + 1))) return null
                return ConfigLine.Section(line.substring(1, end))
            }
            val option = line.removePrefix("--")
            val nameEnd = option.indexOfFirst { !(it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-') }
                .let { if (it < 0) option.length else it }
            val name = option.substring(0, nameEnd)
            if (name.isEmpty()) return null
            val rest = option.substring(nameEnd).trimStart()
            if (isBlankOrComment(rest)) {
                return if (name.startsWith("no-")) ConfigLine.Option(name.removePrefix("no-"), "no") else ConfigLine.Option(name, "yes")
            }
            if (!rest.startsWith('=')) return null
            val value = rest.substring(1).trimStart()
            return when {
                value.startsWith('"') || value.startsWith('\'') -> {
                    val end = value.indexOf(value[0], startIndex = 1)
                    if (end < 0 || !isBlankOrComment(value.substring(end + 1))) return null
                    ConfigLine.Option(name, value.substring(1, end))
                }
                // Fixed-length quoting: `%5%value`.
                value.startsWith('%') -> {
                    val lengthEnd = value.indexOf('%', startIndex = 1)
                    val length = if (lengthEnd < 0) null else value.substring(1, lengthEnd).toIntOrNull()
                    if (length == null || length > value.length - lengthEnd - 1) return null
                    val end = lengthEnd + 1 + length
                    if (!isBlankOrComment(value.substring(end))) return null
                    ConfigLine.Option(name, value.substring(lengthEnd + 1, end))
                }
                // Unquoted: up to an inline comment.
                else -> ConfigLine.Option(name, value.substringBefore('#').trim())
            }
        }

        private fun isBlankOrComment(text: String): Boolean = text.trimStart().let { it.isEmpty() || it.startsWith('#') }

        /** mpv's older names for subtitle options the app writes, each kept under the name the app writes. */
        private val ALIASES: Map<String, String> = mapOf(
            "sub-border-size" to "sub-outline-size",
            "sub-border-color" to "sub-outline-color",
            "sub-shadow-color" to "sub-back-color",
        )

        private const val DEFAULT_PROFILE = "default"
        private const val BOM = "\uFEFF"
        private const val TAG = "mpv"
    }
}
