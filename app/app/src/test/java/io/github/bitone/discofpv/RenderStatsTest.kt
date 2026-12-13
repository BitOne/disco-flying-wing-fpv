/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RenderStatsTest {

    @Test
    fun ratesOverThePeriod() {
        val stats = RenderStats()
        assertNull(stats.line(1_000, 10, longArrayOf(100, 500_000_000, 20, 100_000_000)))
        assertEquals(
            "fpv: video 30.0 fps, gl 35.0 fps (2.0 ms), hud 10.0 draws/s (4.0 ms)",
            stats.line(3_000, 70, longArrayOf(170, 640_000_000, 40, 180_000_000)))
    }

    @Test
    fun newRendererCountsFromZero() {
        val stats = RenderStats()
        stats.line(0, 500, LongArray(4))
        assertEquals(
            "fpv: video 25.0 fps, gl 0.0 fps (0.0 ms), hud 0.0 draws/s (0.0 ms)",
            stats.line(1_000, 25, LongArray(4)))
        assertEquals(
            "fpv: video 0.0 fps, gl 0.0 fps (0.0 ms), hud 0.0 draws/s (0.0 ms)",
            stats.line(2_000, -1, LongArray(4)))
    }

    @Test
    fun noLineWhenTheClockDidNotMove() {
        val stats = RenderStats()
        stats.line(1_000, 0, LongArray(4))
        assertNull(stats.line(1_000, 5, LongArray(4)))
    }
}
