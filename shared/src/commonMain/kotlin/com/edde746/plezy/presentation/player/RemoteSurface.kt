package com.edde746.plezy.presentation.player

import kotlin.math.abs

/**
 * A remote's touch surface (the Siri Remote's touch surface or clickpad), as Apple TV's player reads it.
 *
 * A finger on the surface's left or right edge ([edge]) shows the skip it would click. A horizontal swipe drags along
 * the timeline ([SurfaceSwipe]) once it has clearly travelled, so a click never scrubs.
 */
object RemoteSurface {
    /** How far from the centre, of the way to the side, a finger rests on an edge. */
    const val EDGE = 0.5f

    /** How much of the surface's width a finger travels before its swipe scrubs. */
    const val DEAD_ZONE = 0.08

    /**
     * The edge a finger rests on, from its absolute place on the surface ([x] from -1 at the left to 1 at the right,
     * [y] likewise, both 0 with no finger on it): the right edge (true), the left edge (false), or null for the
     * centre, the top and bottom edges and no finger.
     */
    fun edge(x: Float, y: Float): Boolean? = when {
        x == 0f && y == 0f -> null
        abs(x) < EDGE || abs(x) <= abs(y) -> null
        else -> x > 0
    }
}

/**
 * One finger's horizontal swipe on a remote's touch surface as a drag along the timeline, from where the bar stood as
 * it [began]. It scrubs only once it has travelled [RemoteSurface.DEAD_ZONE] of the surface's width, so the few points
 * a finger rolls as it clicks an edge or the centre never move the preview; a click while the finger is down
 * ([click]) makes the whole touch a click. Past the dead zone the preview follows the finger from the bar's place.
 */
class SurfaceSwipe {
    private var start = 0.0

    /** The travel already spent when the swipe began scrubbing; null before it scrubs. */
    private var offset: Double? = null
    private var armed = false

    /** A finger began a horizontal swipe with the bar at [progress] (0–1). */
    fun began(progress: Double) {
        start = progress
        offset = null
        armed = true
    }

    /** The surface was clicked while the finger was down: this touch scrubs no more. */
    fun click() {
        armed = false
    }

    /**
     * The finger has travelled [travel] of the surface's width since it began (negative to the left): where the
     * preview goes (0–1), or null while the touch doesn't scrub.
     */
    fun moved(travel: Double): Double? {
        if (!armed) return null
        val spent = offset ?: if (abs(travel) < RemoteSurface.DEAD_ZONE) {
            return null
        } else {
            (if (travel > 0) RemoteSurface.DEAD_ZONE else -RemoteSurface.DEAD_ZONE).also { offset = it }
        }
        return (start + travel - spent).coerceIn(0.0, 1.0)
    }

    /** The finger lifted. */
    fun ended() {
        armed = false
        offset = null
    }
}
