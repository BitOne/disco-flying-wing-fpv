/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlanFilesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val plan = FlightPlan(listOf(
        FlightPlan.Waypoint(GeoPoint(45.01, 5.0), 80.0, speed = 15.0, camera = FlightPlan.Camera.VIDEO_START),
        FlightPlan.Waypoint(GeoPoint(45.01, 5.01), 120.0, circleSeconds = 30, camera = FlightPlan.Camera.PHOTOS_START,
            photoInterval = 2.5),
        FlightPlan.Waypoint(GeoPoint(45.0, 5.01), 100.0, camera = FlightPlan.Camera.PHOTOS_STOP),
    ), FlightPlan.End.LAND, GeoPoint(45.0, 5.0))

    @Test
    fun planRoundTrip() {
        val text = PlanFiles.write(plan)
        assertTrue(text.contains("\"fileType\": \"Plan\""))
        assertEquals(plan, PlanFiles.read(text))
        for (end in FlightPlan.End.values()) {
            val p = plan.copy(end = end)
            assertEquals(p, PlanFiles.read(PlanFiles.write(p)))
        }
        // a new, empty plan
        assertEquals(FlightPlan(), PlanFiles.read(PlanFiles.write(FlightPlan())))
        assertNull(PlanFiles.read("hello"))
    }

    @Test
    fun library() {
        val values = mutableMapOf<String, String?>()
        val lib = PlanLibrary(tmp.newFolder("plans"), object : PlanLibrary.Prefs {
            override fun get(key: String) = values[key]
            override fun put(key: String, value: String?) { values[key] = value }
        })
        // the plan from before the library becomes "Plan 1"
        val (name, first) = lib.open(plan)
        assertEquals("Plan 1", name)
        assertEquals(plan, first)
        assertEquals("Plan 2", lib.newName())
        lib.save("Field: north/south", plan.copy(end = FlightPlan.End.CIRCLE))
        assertEquals(listOf("Field north south", "Plan 1"), lib.names())
        assertEquals(FlightPlan.End.CIRCLE, lib.load("Field north south").end)
        assertEquals("Plan 1 2", lib.freeName("Plan 1"))
        assertTrue(lib.rename("Plan 1", "Home field"))
        assertEquals("Home field", lib.current())
        assertEquals(false, lib.rename("Home field", "Field north south"))
        lib.delete("Home field")
        assertNull(lib.current())
        assertEquals("Field north south", lib.open(null).first)
        assertEquals(FlightPlan(), lib.load("missing"))
    }
}
