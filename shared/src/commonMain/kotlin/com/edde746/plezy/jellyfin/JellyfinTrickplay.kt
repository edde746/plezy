package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.ScrubFrame
import com.edde746.plezy.backend.ScrubPreviewSource
import com.edde746.plezy.model.TrickplayInfo
import kotlin.time.Duration

/**
 * Jellyfin sprite-sheet scrub thumbnails for one item and source. The width is the smallest ≥ the tooltip width, else
 * the largest. A frame is a tile of a sheet, and names the adjacent sheet in the direction the scrub entered its own
 * from ([ScrubFrame.SheetTile.nextSheetUrl]), so fast scrubs stay smooth.
 */
class JellyfinTrickplay private constructor(
    val info: TrickplayInfo,
    private val sheetUrl: (width: Int, sheetIndex: Int) -> String,
) : ScrubPreviewSource {
    private var lastSheetIndex: Int? = null

    /** The scrub entered the last sheet from a later one. */
    private var backward = false
    private var disposed = false

    override val isAvailable: Boolean get() = !disposed && info.thumbnailCount > 0

    override fun frameAt(time: Duration): ScrubFrame.SheetTile? {
        val timeMs = time.inWholeMilliseconds
        if (disposed || info.thumbnailCount <= 0 || info.interval <= 0) return null
        val tilesPerSheet = info.tileWidth * info.tileHeight
        if (tilesPerSheet <= 0) return null
        val index = (timeMs / info.interval).coerceIn(0, (info.thumbnailCount - 1).toLong()).toInt()
        val sheet = index / tilesPerSheet
        val inSheet = index - sheet * tilesPerSheet
        val next = nextSheet(sheet, lastSheet = (info.thumbnailCount - 1) / tilesPerSheet)
        return ScrubFrame.SheetTile(
            sheetUrl(sheet), inSheet % info.tileWidth, inSheet / info.tileWidth, info.tileWidth, info.tileHeight, info.width, info.height,
            nextSheetUrl = next?.let(::sheetUrl),
        )
    }

    fun sheetUrl(sheetIndex: Int): String = sheetUrl(info.width, sheetIndex)

    private fun nextSheet(sheet: Int, lastSheet: Int): Int? {
        val last = lastSheetIndex
        if (sheet != last) {
            backward = last != null && sheet < last
            lastSheetIndex = sheet
        }
        return (if (backward) sheet - 1 else sheet + 1).takeIf { it in 0..lastSheet }
    }

    override fun dispose() {
        disposed = true
        lastSheetIndex = null
    }

    companion object {
        const val TARGET_TOOLTIP_WIDTH = 160

        fun create(
            manifest: Map<Int, TrickplayInfo>,
            targetTooltipWidth: Int = TARGET_TOOLTIP_WIDTH,
            sheetUrl: (width: Int, sheetIndex: Int) -> String,
        ): JellyfinTrickplay? = preferred(manifest, targetTooltipWidth)?.let { JellyfinTrickplay(it, sheetUrl) }

        /** The manifest entry the previews use: the smallest width ≥ [targetTooltipWidth], else the largest; null when empty. */
        fun preferred(manifest: Map<Int, TrickplayInfo>, targetTooltipWidth: Int = TARGET_TOOLTIP_WIDTH): TrickplayInfo? {
            val widths = manifest.keys.sorted()
            val width = widths.firstOrNull { it >= targetTooltipWidth } ?: widths.lastOrNull() ?: return null
            return manifest.getValue(width)
        }
    }
}
