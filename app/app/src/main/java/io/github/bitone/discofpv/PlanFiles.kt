/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import org.json.JSONArray
import org.json.JSONObject

/**
 * A flight plan as a file: QGroundControl's `.plan` JSON (fixed wing,
 * heights above the take-off point), with only the steps the Disco plays.
 * The app keeps its plans in this format ([PlanLibrary]) and exports it;
 * [read] reads back what [write] wrote.
 */
object PlanFiles {

    private const val FRAME_MISSION = 2
    private const val FRAME_RELATIVE = 3

    fun write(plan: FlightPlan): String {
        val start = plan.start ?: plan.waypoints.firstOrNull()?.point
        val items = JSONArray()
        var jumpId = 1
        fun add(command: Int, frame: Int, p: List<Double?>, altitude: Double? = null) {
            val o = JSONObject()
            o.put("type", "SimpleItem")
            o.put("command", command)
            o.put("frame", frame)
            o.put("params", JSONArray().apply { p.forEach { put(it ?: JSONObject.NULL) } })
            o.put("autoContinue", true)
            o.put("doJumpId", jumpId++)
            if (altitude != null) {
                o.put("Altitude", altitude)
                o.put("AltitudeMode", 1)
                o.put("AMSLAltAboveTerrain", JSONObject.NULL)
            }
            items.put(o)
        }
        val firstAlt = plan.waypoints.firstOrNull()?.altitude ?: FlightPlan.DEFAULT_ALTITUDE
        // QGC's fixed-wing take-off: climb pitch, then where and how high
        add(Mav.NAV_TAKEOFF, FRAME_RELATIVE, listOf(15.0, 0.0, 0.0, null, start?.latitude ?: 0.0, start?.longitude ?: 0.0, firstAlt), firstAlt)
        for (it in plan.items().drop(1)) {
            when (it.command) {
                Mav.NAV_WAYPOINT -> add(it.command, FRAME_RELATIVE, listOf(0.0, it.p2, 0.0, null, it.lat, it.lon, it.alt), it.alt)
                // the standard layout: id, interval, count, sequence
                Mav.IMAGE_START_CAPTURE -> add(it.command, FRAME_MISSION, listOf(0.0, it.p1, 0.0, null, 0.0, 0.0, 0.0))
                Mav.DO_CHANGE_SPEED -> add(it.command, FRAME_MISSION, listOf(it.p1, it.p2, -1.0, 0.0, 0.0, 0.0, 0.0))
                Mav.NAV_DELAY -> add(it.command, FRAME_MISSION, listOf(it.p1, -1.0, -1.0, -1.0, 0.0, 0.0, 0.0))
                else -> add(it.command, if (it.command == Mav.NAV_LAND || it.command == Mav.NAV_RETURN_TO_LAUNCH) FRAME_RELATIVE else FRAME_MISSION,
                    listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))
            }
        }
        val mission = JSONObject()
            .put("version", 2)
            .put("firmwareType", 3)          // ArduPilot: QGC offers fixed-wing commands
            .put("vehicleType", 1)           // fixed wing
            .put("globalPlanAltitudeMode", 1) // relative to the take-off point
            .put("cruiseSpeed", FlightPlan.CRUISE)
            .put("hoverSpeed", 5)
            .put("plannedHomePosition", JSONArray().put(start?.latitude ?: 0.0).put(start?.longitude ?: 0.0).put(0))
            .put("items", items)
        return JSONObject()
            .put("fileType", "Plan")
            .put("version", 1)
            .put("groundStation", "Disco FPV")
            .put("mission", mission)
            .put("geoFence", JSONObject().put("version", 2).put("circles", JSONArray()).put("polygons", JSONArray()))
            .put("rallyPoints", JSONObject().put("version", 2).put("points", JSONArray()))
            .toString(2)
    }

    /** The plan in a file [write] wrote; null when it isn't one. */
    fun read(text: String): FlightPlan? {
        val mission = try { JSONObject(text).optJSONObject("mission") } catch (e: Exception) { null } ?: return null
        val items = mission.optJSONArray("items") ?: return null
        val start = mission.optJSONArray("plannedHomePosition")?.let { a ->
            GeoPoint(a.optDouble(0), a.optDouble(1)).takeIf { !it.latitude.isNaN() && !it.longitude.isNaN() &&
                !(it.latitude == 0.0 && it.longitude == 0.0) }
        }
        val wps = mutableListOf<FlightPlan.Waypoint>()
        var end = FlightPlan.End.CIRCLE
        fun update(f: (FlightPlan.Waypoint) -> FlightPlan.Waypoint) {
            if (wps.isNotEmpty()) wps[wps.size - 1] = f(wps.last())
        }
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            val a = o.optJSONArray("params") ?: JSONArray()
            fun p(k: Int) = if (k < a.length() && !a.isNull(k)) a.optDouble(k) else Double.NaN
            when (o.optInt("command")) {
                Mav.NAV_WAYPOINT -> wps += FlightPlan.Waypoint(GeoPoint(p(4), p(5)), p(6))
                Mav.DO_CHANGE_SPEED -> update { it.copy(speed = p(1)) }
                Mav.NAV_DELAY -> update { it.copy(circleSeconds = p(0).toInt()) }
                Mav.VIDEO_START_CAPTURE -> update { it.copy(camera = FlightPlan.Camera.VIDEO_START) }
                Mav.VIDEO_STOP_CAPTURE -> update { it.copy(camera = FlightPlan.Camera.VIDEO_STOP) }
                Mav.IMAGE_START_CAPTURE -> update { it.copy(camera = FlightPlan.Camera.PHOTOS_START, photoInterval = p(1)) }
                Mav.IMAGE_STOP_CAPTURE -> update { it.copy(camera = FlightPlan.Camera.PHOTOS_STOP) }
                Mav.NAV_RETURN_TO_LAUNCH -> end = FlightPlan.End.RETURN_HOME
                Mav.NAV_LAND -> end = FlightPlan.End.LAND
            }
        }
        return FlightPlan(wps, end, start)
    }
}
