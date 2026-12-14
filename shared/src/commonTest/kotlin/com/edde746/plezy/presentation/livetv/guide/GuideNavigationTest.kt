package com.edde746.plezy.presentation.livetv.guide

import com.edde746.plezy.livetv.LiveTvChannel
import com.edde746.plezy.livetv.LiveTvProgram
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GuideNavigationTest {
    private val windowStart = 100_000L

    private fun row(key: String, offset: Long, length: Long, count: Int): List<LiveTvProgram> = (0 until count).map {
        val begin = windowStart + offset + it * length
        LiveTvProgram(ratingKey = "$key-$it", title = "$key $it", beginsAt = begin, endsAt = begin + length, channelIdentifier = key)
    }

    private fun grid(rows: List<List<LiveTvProgram>>): GuideGrid {
        val channels = rows.indices.map { LiveTvChannel(key = "c$it") }
        return GuideGrid(channels, channels.indices.toList(), windowStart, windowStart) { channel -> rows[channel.key.drop(1).toInt()] }
    }

    private fun GuideFocus.move(direction: GuideDirection, grid: GuideGrid): GuideFocus = guideMove(this, direction, grid).focus

    private fun GuideFocus.right(times: Int, grid: GuideGrid): GuideFocus = (0 until times).fold(this) { focus, _ -> focus.move(GuideDirection.RIGHT, grid) }

    @Test
    fun `up and down through a long airing return to the time last moved to`() {
        val shorts = row("short", 0, 1800, 8)
        val long = row("long", 0, 4 * 3600, 1)
        val grid = grid(listOf(shorts, long, row("short2", 0, 1800, 8)))
        val start = GuideFocus(zone = GuideZone.GRID, channelIndex = 0).right(4, grid)
        assertEquals(shorts[3], start.program)

        val onLong = start.move(GuideDirection.DOWN, grid)
        assertEquals(long[0], onLong.program)
        assertEquals("short2 3", onLong.move(GuideDirection.DOWN, grid).program?.title)
        assertEquals(shorts[3], onLong.move(GuideDirection.UP, grid).program)
    }

    @Test
    fun `repeated up and down over staggered rows keep the same time`() {
        val rows = (0 until 6).map { row("r$it", it * 600L - 1800, 1800, 10) }
        val grid = grid(rows)
        var focus = GuideFocus(zone = GuideZone.GRID, channelIndex = 0).right(4, grid)
        val anchor = focus.program!!.beginsAt!!
        repeat(3) {
            repeat(5) {
                focus = focus.move(GuideDirection.DOWN, grid)
                val program = focus.program!!
                assertTrue(program.beginsAt!! <= anchor && program.endsAt!! > anchor, "${program.title} misses the time")
            }
            repeat(5) { focus = focus.move(GuideDirection.UP, grid) }
            assertEquals(rows[0][4], focus.program)
        }
    }
}
