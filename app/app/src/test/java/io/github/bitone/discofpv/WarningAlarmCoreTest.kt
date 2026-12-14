/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WarningAlarmCoreTest {

    @Test
    fun soundsWhenAWarningAppearsThenAsAReminder() {
        val c = WarningAlarmCore()
        assertFalse(c.shouldSound(emptySet(), 0))
        assertTrue(c.shouldSound(setOf("STRONG WIND"), 1_000))
        assertFalse(c.shouldSound(setOf("STRONG WIND"), 5_000))
        assertTrue(c.shouldSound(setOf("STRONG WIND", "BATTERY: GO HOME"), 6_000))
        assertFalse(c.shouldSound(setOf("STRONG WIND", "BATTERY: GO HOME"), 20_000))
        assertTrue(c.shouldSound(setOf("STRONG WIND", "BATTERY: GO HOME"), 26_000))
    }

    @Test
    fun aWarningThatComesBackSoundsAgain() {
        val c = WarningAlarmCore()
        assertTrue(c.shouldSound(setOf("STRONG WIND"), 0))
        assertFalse(c.shouldSound(emptySet(), 1_000))
        assertTrue(c.shouldSound(setOf("STRONG WIND"), 2_000))
    }
}
