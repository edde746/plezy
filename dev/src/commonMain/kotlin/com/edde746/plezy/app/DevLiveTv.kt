package com.edde746.plezy.app

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.livetv.LiveTvProgram
import com.edde746.plezy.livetv.LiveTvSupport
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.livetv.LiveTvServers
import com.edde746.plezy.presentation.livetv.guide.GuideLayout
import kotlin.time.Instant

/** Which Live TV load `--dev-fail-live-tv` fails once: the guide's window or a show's schedule. */
enum class DevLiveTvFailure { GUIDE, SCHEDULE }

/**
 * Live TV's servers with the first request for [failure]'s airings failing as an unreachable server; every later one
 * goes through. The guide asks for its window ([GuideLayout.WINDOW_SECONDS]), a show's schedule for a longer span.
 */
class DevLiveTvFailures(private val failure: DevLiveTvFailure) {
    private var failed = false

    fun wrap(servers: LiveTvServers): LiveTvServers = object : LiveTvServers {
        override val entries get() = servers.entries
        override fun client(serverId: ServerId): MediaBackend? = servers.client(serverId)?.let(::failing)
    }

    private fun failing(backend: MediaBackend): MediaBackend = object : MediaBackend by backend {
        override val liveTv: LiveTvSupport = object : LiveTvSupport by backend.liveTv {
            override suspend fun fetchSchedule(from: Instant?, to: Instant?): List<LiveTvProgram> {
                if (!failed && matches(from, to)) {
                    failed = true
                    throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "Development failure of ${failure.name.lowercase()}")
                }
                return backend.liveTv.fetchSchedule(from, to)
            }
        }
    }

    private fun matches(from: Instant?, to: Instant?): Boolean {
        val span = if (from != null && to != null) (to - from).inWholeSeconds else return false
        return when (failure) {
            DevLiveTvFailure.GUIDE -> span == GuideLayout.WINDOW_SECONDS
            DevLiveTvFailure.SCHEDULE -> span > GuideLayout.WINDOW_SECONDS
        }
    }
}
