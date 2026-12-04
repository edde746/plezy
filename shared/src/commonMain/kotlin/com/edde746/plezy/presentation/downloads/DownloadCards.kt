package com.edde746.plezy.presentation.downloads

import com.edde746.plezy.image.Artwork
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.hiddenEpisodeLabel
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.gridCaption
import com.edde746.plezy.presentation.browse.placeholderKind

/**
 * A downloaded [item] as the Downloads screen's card: its stored artwork ([artworkPath], a local file) in the shape
 * [options]' episode poster mode gives it, and an episode's caption as the library's episode cards have it ("S1 E4 ·
 * <episode title>", under the show's name), both as the library shows them; the watch badges from its offline watch
 * state, a title's year, a folder's item count. Unwatched episode titles follow the spoiler setting.
 */
fun downloadCard(item: MediaItem, artworkPath: String?, options: CardOptions, folderCount: Int? = null): MediaCardUi {
    val hiddenLabel = item.hiddenEpisodeLabel(options.hideSpoilers)
    val caption = when {
        hiddenLabel != null -> hiddenLabel.takeIf { item.grandparentTitle != null }
        item.isEpisode -> item.gridCaption(options.showEpisodeNumber)
        item.isSeason -> item.parentTitle
        item.kind == MediaKind.ALBUM -> item.parentTitle
        folderCount != null -> folderCount.toString()
        else -> item.year?.toString()
    }
    val unwatched = if (item.isShow || item.isSeason) ((item.leafCount ?: 0) - (item.viewedLeafCount ?: 0)).coerceAtLeast(0) else 0
    return MediaCardUi(
        id = item.globalKey,
        title = if (hiddenLabel != null) item.grandparentTitle ?: hiddenLabel else item.displayTitle,
        caption = caption,
        shape = com.edde746.plezy.presentation.layout.CardShape.valueOf(item.cardShape(options.episodePosterMode).name),
        placeholder = placeholderKind(item.kind),
        artwork = Artwork.fixed(artworkPath),
        watched = item.isWatched && unwatched == 0 && !item.isDownloadsFolder,
        progress = item.viewOffsetMs?.let { offset -> item.durationMs?.takeIf { it > 0 }?.let { offset.toDouble() / it } }
            ?.takeIf { it > 0 && it < 1 },
        unwatchedCount = unwatched,
    )
}
