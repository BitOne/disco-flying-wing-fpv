/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class FlightLogStoreTest {

    @Test
    fun theDiscoNameIsReadFromTheFirstLine() {
        val store = FlightLogStore(Files.createTempDirectory("flights").toFile())
        val file = store.newFile(0)
        file.writeText(FlightLogStore.DISCO_PREFIX + "DISCO-999\n" + FlightSample.CSV_HEADER + "\n")
        assertEquals("DISCO-999", store.disco(file))
        assertEquals(emptyList<FlightSample>(), store.read(file))
    }

    @Test
    fun anOldFlightHasNoDiscoName() {
        val store = FlightLogStore(Files.createTempDirectory("flights").toFile())
        val file = store.newFile(0)
        file.writeText(FlightSample.CSV_HEADER + "\n")
        assertNull(store.disco(file))
    }
}
