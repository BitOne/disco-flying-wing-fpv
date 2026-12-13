/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoEventsTest {

    @Test
    fun aShotEndingOrANewMediaIsAPhoto() {
        assertTrue(PhotoEvents.taken("STARTED", null, "STOPPED", null))
        assertTrue(PhotoEvents.taken("STOPPED", "a", "STOPPED", "b"))
    }

    @Test
    fun theFirstStateIsNotAPhoto() {
        assertFalse(PhotoEvents.taken(null, null, "STOPPED", "a"))
        assertFalse(PhotoEvents.taken("STOPPED", "a", "STOPPED", "a"))
        assertFalse(PhotoEvents.taken("STOPPED", null, "STARTED", null))
    }
}
