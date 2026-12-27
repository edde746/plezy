package com.edde746.plezy.presentation.seerr

import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.seerr.SeerrClient
import com.edde746.plezy.seerr.SeerrMediaInfo
import com.edde746.plezy.seerr.SeerrMediaStatus
import com.edde746.plezy.seerr.SeerrPermission
import com.edde746.plezy.seerr.SeerrProduct
import com.edde746.plezy.seerr.SeerrRequest
import com.edde746.plezy.seerr.SeerrRequestStatus
import com.edde746.plezy.seerr.SeerrSeason
import com.edde746.plezy.strings.T

/** Why a title, or one of its seasons, can't be requested: what Seerr already has or is doing for it. */
enum class SeerrBlock {
    AVAILABLE,
    PARTIALLY_AVAILABLE,
    PROCESSING,
    REQUESTED,

    /** Seerr couldn't hand the request on. It keeps the request, and refuses another until a manager retries or deletes it. */
    FAILED,
    BLOCKLISTED,
    ;

    /** The state in words: "Available", "Requested". */
    val label: String
        get() = when (this) {
            AVAILABLE -> T.seerr.statusAvailable
            PARTIALLY_AVAILABLE -> T.seerr.statusPartiallyAvailable
            PROCESSING -> T.seerr.statusProcessing
            REQUESTED -> T.seerr.statusRequested
            FAILED -> T.explore.badge.requestFailed
            BLOCKLISTED -> T.seerr.statusBlocklisted
        }
}

/**
 * A title's standing on its Seerr instance in one variant ([is4k]), as the Seerr web UI judges it from [info] (null:
 * Seerr has never seen the title) and the instance's [product]: what is available, being processed or claimed by a
 * pending, approved or failed request can't be requested again. A failed arr push can leave the media status Processing
 * or Pending behind, so what only a failed request claims reads as failed; a deleted title may be requested again.
 */
internal class SeerrAvailability(private val info: SeerrMediaInfo?, private val product: SeerrProduct, private val is4k: Boolean) {
    private val variantRequests: List<SeerrRequest> = info?.requests.orEmpty().filter { (it.is4k ?: false) == is4k }

    /** The variant's requests that still claim the title: waiting for approval, or approved. */
    private val activeRequests = variantRequests.filter { it.status == SeerrRequestStatus.PENDING || it.status == SeerrRequestStatus.APPROVED }

    private val failedRequests = variantRequests.filter { it.status == SeerrRequestStatus.FAILED }

    /** Why the movie (or the show as a whole) can't be requested; null when it can. */
    val movieBlock: SeerrBlock?
        get() {
            val info = info ?: return null
            return block(status(info.statusCode, info.status4kCode), activeRequests.isNotEmpty(), failedRequests.isNotEmpty())
        }

    /** Why season [seasonNumber] can't be requested; null when it can. */
    fun seasonBlock(seasonNumber: Int): SeerrBlock? {
        val info = info ?: return null
        val season = info.seasons?.firstOrNull { it.seasonNumber == seasonNumber }
        return block(
            status(season?.statusCode, season?.status4kCode),
            coveredByRequest = activeRequests.any { it.covers(seasonNumber) },
            coveredByFailed = failedRequests.any { it.covers(seasonNumber) },
        )
    }

    /** A title on the blocklist is on it for both variants. */
    private fun status(code: Int?, code4k: Int?): SeerrMediaStatus {
        val status = SeerrMediaStatus.resolve(code, product)
        return if (is4k && status != SeerrMediaStatus.BLOCKLISTED) SeerrMediaStatus.resolve(code4k, product) else status
    }

    private fun block(status: SeerrMediaStatus, coveredByRequest: Boolean, coveredByFailed: Boolean): SeerrBlock? = when (status) {
        SeerrMediaStatus.AVAILABLE -> SeerrBlock.AVAILABLE
        SeerrMediaStatus.PARTIALLY_AVAILABLE -> SeerrBlock.PARTIALLY_AVAILABLE
        SeerrMediaStatus.PROCESSING, SeerrMediaStatus.PENDING -> when {
            coveredByFailed && !coveredByRequest -> SeerrBlock.FAILED
            status == SeerrMediaStatus.PROCESSING -> SeerrBlock.PROCESSING
            else -> SeerrBlock.REQUESTED
        }
        SeerrMediaStatus.BLOCKLISTED -> SeerrBlock.BLOCKLISTED
        SeerrMediaStatus.UNKNOWN, SeerrMediaStatus.DELETED -> when {
            coveredByRequest -> SeerrBlock.REQUESTED
            coveredByFailed -> SeerrBlock.FAILED
            else -> null
        }
    }

    private fun SeerrRequest.covers(seasonNumber: Int): Boolean = seasons?.any { it.seasonNumber == seasonNumber } == true
}

/**
 * Whether the user may request a title in some variant ([offered]), and why none can be requested now ([blocked], null
 * when one can): normal quality's reason where the user may request that, else 4K's.
 */
internal data class SeerrRequestOffer(val offered: Boolean, val blocked: SeerrBlock?)

/**
 * What [client]'s user can request of the title [tmdbId] of [kind], as its request sheet would judge it: normal quality
 * and 4K, each where the user's permissions and the instance's settings allow it. A show counts by its seasons with
 * episodes (specials aside): once none can be requested it is [SeerrBlock.AVAILABLE] when every one is,
 * [SeerrBlock.BLOCKLISTED] when one is on the blocklist, [SeerrBlock.FAILED] when only failed requests claim the rest,
 * else [SeerrBlock.REQUESTED].
 */
internal suspend fun seerrRequestOffer(client: SeerrClient, kind: MediaKind, tmdbId: Int): SeerrRequestOffer {
    val settings = client.getPublicSettings()
    val movie = kind == MediaKind.MOVIE
    val permissions = client.session.permissions
    val enabled4k = if (movie) settings.movie4kEnabled else settings.series4kEnabled
    val variants = listOf(false, true).filter { is4k -> (!is4k || enabled4k) && SeerrPermission.canRequest(permissions, movie, is4k) }
    if (variants.isEmpty()) return SeerrRequestOffer(offered = false, blocked = null)
    val details = if (movie) client.getMovie(tmdbId) else client.getTv(tmdbId)
    val seasons = details.seasons.orEmpty().filter { it.requestable }
    val blocks = variants.map { is4k ->
        val availability = SeerrAvailability(details.mediaInfo, settings.product, is4k)
        if (movie) availability.movieBlock else showBlock(seasons.map { availability.seasonBlock(it.seasonNumber) })
    }
    return SeerrRequestOffer(offered = true, blocked = if (blocks.any { it == null }) null else blocks.first())
}

internal fun showBlock(seasons: List<SeerrBlock?>): SeerrBlock? = when {
    seasons.isEmpty() || seasons.any { it == null } -> null
    seasons.all { it == SeerrBlock.AVAILABLE } -> SeerrBlock.AVAILABLE
    SeerrBlock.BLOCKLISTED in seasons -> SeerrBlock.BLOCKLISTED
    seasons.all { it == SeerrBlock.AVAILABLE || it == SeerrBlock.PARTIALLY_AVAILABLE || it == SeerrBlock.FAILED } && SeerrBlock.FAILED in seasons -> SeerrBlock.FAILED
    else -> SeerrBlock.REQUESTED
}

/** A season a request can name: a numbered one (not the specials) with episodes. */
internal val SeerrSeason.requestable: Boolean get() = seasonNumber > 0 && (episodeCount ?: 0) > 0
