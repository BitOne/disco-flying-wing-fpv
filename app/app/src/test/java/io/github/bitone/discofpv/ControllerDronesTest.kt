/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import io.github.bitone.discofpv.ControllerDrones.Entry
import io.github.bitone.discofpv.ControllerDrones.Security
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerDronesTest {

    private val mine = Entry("PI040409AA7E123456", "DISCO-123456", -70, true, Security.NONE)
    private val fake = Entry("PI040409FAKE654321", "DISCO-654321", -40, false, Security.NONE)
    private val locked = Entry("PI040409FAKE111111", "DISCO-111111", -50, false, Security.PASSWORD)

    @Test
    fun connectedFirstThenKnownThenSignal() {
        assertEquals(listOf(mine, fake, locked), ControllerDrones.sorted(listOf(locked, fake, mine), null))
        assertEquals(listOf(fake, mine, locked), ControllerDrones.sorted(listOf(locked, mine, fake), "DISCO-654321"))
    }

    @Test
    fun signalWords() {
        assertEquals("strong", ControllerDrones.signal(-40))
        assertEquals("fair", ControllerDrones.signal(-70))
        assertEquals("weak", ControllerDrones.signal(-80))
    }

    @Test
    fun labels() {
        assertEquals("DISCO-123456\nPI040409AA7E123456: connected, fair signal (-70 dBm)",
            ControllerDrones.label(mine, "DISCO-123456"))
        assertEquals("DISCO-111111\nPI040409FAKE111111: new, strong signal (-50 dBm), needs its password",
            ControllerDrones.label(locked, null))
    }

    @Test
    fun passwordOnlyWhenNotSaved() {
        assertTrue(ControllerDrones.needsPassword(locked))
        assertFalse(ControllerDrones.needsPassword(locked.copy(security = Security.SAVED_PASSWORD)))
        assertFalse(ControllerDrones.needsPassword(fake))
    }
}
