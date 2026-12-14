/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceLabelsTest {

    @Test
    fun aUniqueNameStaysAsItIs() {
        assertEquals("DISCO-999", DeviceLabels.label("DISCO-999", "PI040409FAKEA8569F", listOf("DISCO-999", "DISCO-007377")))
    }

    @Test
    fun twoDiscosWithOneNameShowTheirSerials() {
        val names = listOf("DISCO-007377", "DISCO-007377")
        assertEquals("DISCO-007377 (serial ...A8569F)", DeviceLabels.label("DISCO-007377", "PI040409FAKEA8569F", names))
    }
}
