/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandLogTest {

    @Test
    fun namesOldestFirst() {
        assertEquals(listOf("log.2", "log.1", "log"), CommandLog.names("log", 2))
        assertEquals(CommandLog.ROTATED + 1, CommandLog.names("log").size)
    }
}
