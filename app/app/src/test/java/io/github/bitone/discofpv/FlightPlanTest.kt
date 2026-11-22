/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightPlanTest {

    private val home = GeoPoint(45.0, 5.0)
    private val plan = FlightPlan(listOf(
        FlightPlan.Waypoint(GeoPoint(45.01, 5.0), 80.0),
        FlightPlan.Waypoint(GeoPoint(45.01, 5.01), 120.0),
    ))

    @Test
    fun lengthAndChecks() {
        // 1112 m north, 787 m east, then back home (about 1362 m)
        assertEquals(3261.0, plan.length(home), 10.0)
        // landing at the last waypoint: no way back
        assertEquals(1899.0, plan.copy(end = FlightPlan.End.LAND).length(home), 10.0)
        assertEquals(1362.0, plan.farthest(home)!!, 5.0)
        assertTrue(plan.problems(home, 150.0, 2000.0, true).isEmpty())
        assertEquals(listOf("Waypoint 2 is above the maximum altitude (100 m)"), plan.problems(home, 100.0, 2000.0, true))
        assertEquals(1, plan.problems(home, 150.0, 1000.0, true).size)
        assertTrue(plan.problems(home, 150.0, 1000.0, false).isEmpty())
        assertEquals(1, plan.copy(waypoints = listOf(FlightPlan.Waypoint(home, 10.0))).problems(home, null, null, false).size)
    }

    @Test
    fun progress() {
        // item 0 is the take-off
        assertEquals(null, plan.waypointDone(0))
        assertEquals(1, plan.waypointDone(1))
        assertEquals(2, plan.waypointDone(3))
        // take-off, 2 waypoints, return home: the 4th item (index 3) ends it
        assertEquals(4, plan.itemCount())
        assertEquals(false, plan.finished(2))
        assertEquals(true, plan.finished(3))
        assertEquals(true, plan.copy(end = FlightPlan.End.CIRCLE).finished(2))
        val old = FlightPlan.parse("45.0100000,5.0000000,80.0;45.0100000,5.0100000,120.0", "LAND")
        assertEquals(plan.copy(end = FlightPlan.End.LAND), old)
        assertEquals(FlightPlan(), FlightPlan.parse(null, null))
    }

    @Test
    fun actionsInTheFile() {
        val p = FlightPlan(listOf(
            FlightPlan.Waypoint(GeoPoint(45.01, 5.0), 80.0, speed = 15.0, camera = FlightPlan.Camera.VIDEO_START),
            FlightPlan.Waypoint(GeoPoint(45.01, 5.01), 120.0, circleSeconds = 30, camera = FlightPlan.Camera.PHOTOS_START,
                photoInterval = 2.5),
            FlightPlan.Waypoint(GeoPoint(45.0, 5.01), 100.0, camera = FlightPlan.Camera.PHOTOS_STOP),
        ), FlightPlan.End.LAND)
        val lines = p.mavlinkFile().lines()
        assertEquals("QGC WPL 120", lines[0])
        assertEquals("0\t0\t3\t22\t0.000000\t0.000000\t0.000000\t0.000000\t0.000000\t0.000000\t0.000000\t1", lines[1])
        assertEquals("1\t0\t3\t16\t0.000000\t30.000000\t0.000000\t0.000000\t45.010000\t5.000000\t80.000000\t1", lines[2])
        assertEquals("2\t0\t3\t178\t1.000000\t15.000000\t0.000000\t0.000000\t0.000000\t0.000000\t0.000000\t1", lines[3])
        assertEquals("3\t0\t3\t2500", lines[4].split('\t').take(4).joinToString("\t"))
        // waypoint 2: photos (Parrot's layout: interval, count, format), then circling
        assertEquals("5\t0\t3\t2000\t2.500000\t0.000000\t12.000000", lines[6].split('\t').take(7).joinToString("\t"))
        assertEquals("6\t0\t3\t93\t30.000000", lines[7].split('\t').take(5).joinToString("\t"))
        assertEquals("8\t0\t3\t2001", lines[9].split('\t').take(4).joinToString("\t"))
        assertEquals("9\t0\t3\t21", lines[10].split('\t').take(4).joinToString("\t"))
        // progress counts waypoints, not steps
        assertEquals(10, p.itemCount())
        assertEquals(1, p.waypointDone(3))
        assertEquals(2, p.waypointDone(6))
        assertEquals(3, p.waypointDone(9))
        assertTrue(p.finished(9))
        assertEquals("120 m, circle 30 s, photos every 2.5 s", p.describe(p.waypoints[1]))
        assertEquals("80 m, 15 m/s, video on", p.describe(p.waypoints[0]))
        // the circling adds its time; speeds change from where they are set
        val legs = Geo.distance(home, p.waypoints[0].point) / 12 + Geo.distance(p.waypoints[0].point, p.waypoints[1].point) / 15 +
            Geo.distance(p.waypoints[1].point, p.waypoints[2].point) / 15
        assertEquals(legs + 30, p.duration(home), 0.5)
    }

    @Test
    fun startCheck() {
        assertEquals(FlightPlan.StartCheck.Ok, plan.startCheck(GeoPoint(45.008, 5.0), null, false))
        // first waypoint 1.6 km away (all within range): asks
        val warn = plan.copy(waypoints = plan.waypoints.reversed()).startCheck(GeoPoint(45.0, 4.995), null, false)
        assertEquals(1620.0, (warn as FlightPlan.StartCheck.Warn).distance, 20.0)
        // drawn for another field, 20 km away: refused
        val other = plan.startCheck(GeoPoint(45.2, 5.0), null, false)
        assertEquals(FlightPlan.StartCheck.Why.OUT_OF_RANGE, (other as FlightPlan.StartCheck.Refuse).why)
        // beyond the Disco's flying zone
        val zone = plan.startCheck(home, 1000.0, true)
        assertEquals(FlightPlan.StartCheck.Why.BEYOND_ZONE, (zone as FlightPlan.StartCheck.Refuse).why)
        assertEquals(FlightPlan.StartCheck.Why.NO_POSITION, (plan.startCheck(null, null, false) as FlightPlan.StartCheck.Refuse).why)
        assertEquals(FlightPlan.StartCheck.Why.EMPTY, (FlightPlan().startCheck(home, null, false) as FlightPlan.StartCheck.Refuse).why)
    }
}
