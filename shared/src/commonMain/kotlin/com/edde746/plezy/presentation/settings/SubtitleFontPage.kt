package com.edde746.plezy.presentation.settings

import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.log.Log
import com.edde746.plezy.playback.ImportedSubtitleFont
import com.edde746.plezy.playback.NotAFontException
import com.edde746.plezy.playback.SubtitleFonts
import com.edde746.plezy.settings.AppSettings
import com.edde746.plezy.strings.T
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Settings → Subtitle Styling → Font: the family plain-text subtitles are drawn in (`subtitle_font`), one row per
 * choice, the chosen one marked. Default (the app's own font, null) first; then, where fonts can be imported
 * ([SubtitleFonts.imported]: not on TVs), the imported ones, a family once with its files' names, each deletable, and
 * Add Font File…, whose font is chosen once imported; then the system's families. A family stored but no longer on
 * the device shows under Default, marked as missing. Deleting the chosen font goes back to Default. The lists are
 * read again whenever the page shows ([resumed]).
 */
internal class SubtitleFontPage(
    settings: DeviceSettingsRepository,
    private val fonts: SubtitleFonts,
    parentScope: CoroutineScope,
) : RowPageStore(settings, parentScope, { T.subtitlingStyling.font }) {
    /** The system's families and the imported fonts; null until first read. */
    private val lists = MutableStateFlow<Lists?>(null)

    private data class Lists(val system: List<String>, val imported: List<ImportedSubtitleFont>)

    override val loading: Boolean get() = lists.value == null

    init {
        follow(lists) {}
        start(listOf(AppSettings.subtitleFont))
        scope.launch { read() }
    }

    override fun build(rows: Rows): List<SettingsGroup> {
        val lists = lists.value ?: return emptyList()
        val chosen = value(AppSettings.subtitleFont)
        val importedFamilies = lists.imported.groupBy { it.face.family }
        val known = chosen == null || chosen in importedFamilies || chosen in lists.system
        val default = listOfNotNull(
            rows.option(DEFAULT, T.subtitlingStyling.fontDefault, T.subtitlingStyling.fontDefaultDescription, chosen == null) { pick(null) },
            if (known) null else rows.option(MISSING, chosen.orEmpty(), T.subtitlingStyling.fontMissing, selected = true) {},
        )
        val imported = fonts.imported?.let {
            importedFamilies.map { (family, files) ->
                rows.option(
                    IMPORTED + family, family, files.joinToString(", ") { it.face.fullName }, chosen == family,
                    removeLabel = T.subtitlingStyling.removeFont(family),
                    onRemove = { askDelete(family, chosen == family) },
                ) { pick(family) }
            } + rows.link(
                ADD, T.subtitlingStyling.addFontFile, T.subtitlingStyling.addFontFileDescription, SettingIcon.ADD, LinkTrailing.NONE,
                subtitleLines = 2,
            ) {
                emit(SettingsEvent.OpenFontFile)
            }
        }
        val system = lists.system.filter { it !in importedFamilies }.map { family ->
            rows.option(SYSTEM + family, family, null, chosen == family) { pick(family) }
        }
        return listOfNotNull(
            SettingsGroup("default", null, default, footer = T.subtitlingStyling.fontFootnote),
            imported?.let { SettingsGroup("imported", T.subtitlingStyling.importedFonts, it) },
            SettingsGroup("system", T.subtitlingStyling.systemFonts, system),
        )
    }

    override fun resumed() {
        scope.launch { read() }
    }

    /** The picked font file's [bytes] (null: cancelled): kept, listed and chosen, or "isn't a font". */
    override fun imported(bytes: ByteArray?) {
        val store = fonts.imported ?: throw IllegalStateException("This device imports no fonts")
        bytes ?: return
        scope.launch {
            val font = try {
                store.import(bytes)
            } catch (e: NotAFontException) {
                message(T.subtitlingStyling.notAFont, error = true)
                return@launch
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, e) { "Importing a subtitle font failed" }
                message(T.settings.saveFailed, error = true)
                return@launch
            }
            read()
            write(AppSettings.subtitleFont, font.face.family)
        }
    }

    private fun pick(family: String?) {
        if (family != value(AppSettings.subtitleFont)) write(AppSettings.subtitleFont, family)
    }

    private fun askDelete(family: String, chosen: Boolean) {
        val store = checkNotNull(fonts.imported)
        confirmFirst(DELETE, T.subtitlingStyling.removeFontTitle, T.subtitlingStyling.removeFontMessage(family), T.common.delete, destructive = true) {
            scope.launch {
                val deleted = guarded("deleting the subtitle font $family") { store.remove(family) }
                if (deleted && chosen) write(AppSettings.subtitleFont, null)
                read()
            }
        }
    }

    /** Reads the system's families and the imported fonts; a list that can't be read is logged and shows empty. */
    private suspend fun read() {
        val system = listed("the system's fonts") { fonts.systemFamilies() }
        val imported = fonts.imported?.let { store -> listed("the imported fonts") { store.list() } }.orEmpty()
        lists.value = Lists(system, imported)
    }

    private suspend fun <T> listed(what: String, read: suspend () -> List<T>): List<T> = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, e) { "Reading $what failed" }
        emptyList()
    }

    companion object {
        const val DEFAULT = "default"
        const val MISSING = "missing"
        const val ADD = "add"
        const val DELETE = "delete"

        /** Row ids: the prefix, then the family. */
        const val IMPORTED = "imported."
        const val SYSTEM = "system."
    }
}
