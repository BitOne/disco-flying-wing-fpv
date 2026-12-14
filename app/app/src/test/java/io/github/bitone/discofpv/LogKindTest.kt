/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogKindTest {

    @Test
    fun nothingCheckedIsNoLog() {
        assertEquals(emptyList<String>(), LogKind.filter(emptySet()))
    }

    @Test
    fun onlyTheCheckedKindsGoThrough() {
        val f = LogKind.filter(setOf(LogKind.FRAME_RATE))
        assertTrue("Headset:I" in f)
        assertTrue("arsdkcore_command:S" in f)
        assertTrue("DroneScreen:S" in f)
        assertEquals("*:S", f.last())
    }

    @Test
    fun theSystemKindKeepsEveryOtherTagAtInfo() {
        val f = LogKind.filter(setOf(LogKind.COMMANDS, LogKind.SYSTEM))
        assertTrue("arsdkcore_command:D" in f)
        assertTrue("Headset:S" in f)
        assertEquals("*:I", f.last())
    }
}
