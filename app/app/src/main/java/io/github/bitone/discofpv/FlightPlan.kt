/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import java.util.Locale
import kotlin.math.roundToInt

/**
 * A flight plan (T9.8): waypoints with their height above the take-off
 * point, what the Disco does on reaching each one, and what it does at
 * the end. Turned into the MAVLink file the Disco plays ("QGC WPL 120",
 * the layout GroundSdk's MavlinkFiles writes) with only the commands the
 * Disco's firmware 1.7.1 plays (NOTES.md section 42):
 *
 * - take-off (NAV_TAKEOFF), always first;
 * - each waypoint (NAV_WAYPOINT, 30 m acceptance radius), then its
 *   actions: a new speed (DO_CHANGE_SPEED, ground speed as Parrot
 *   documents it), circling there for a while (NAV_DELAY), the camera
 *   (VIDEO_START/STOP_CAPTURE, IMAGE_START_CAPTURE every n seconds,
 *   IMAGE_STOP_CAPTURE);
 * - the end: return home (NAV_RETURN_TO_LAUNCH), land (NAV_LAND), or
 *   nothing, where the Disco circles at the last waypoint.
 *
 * Not offered: panoramas and regions of interest (a hovering drone's;
 * the Disco's camera looks ahead), the Sequoia's photo sensors.
 */
data class FlightPlan(
    val waypoints: List<Waypoint> = emptyList(),
    val end: End = End.RETURN_HOME,
    /** Where the plan was drawn to take off from, if known (a QGC plan's planned home). */
    val start: GeoPoint? = null,
) {

    data class Waypoint(
        val point: GeoPoint,
        val altitude: Double,
        /** Ground speed from here on, m/s; null keeps the current one. */
        val speed: Double? = null,
        /** Circles here for this long before going on, seconds. */
        val circleSeconds: Int = 0,
        val camera: Camera = Camera.NONE,
        /** Seconds between photos, for [Camera.PHOTOS_START]. */
        val photoInterval: Double = DEFAULT_PHOTO_INTERVAL,
    )

    enum class End { RETURN_HOME, LAND, CIRCLE }

    /** What the camera starts or stops on reaching a waypoint. */
    enum class Camera { NONE, VIDEO_START, VIDEO_STOP, PHOTOS_START, PHOTOS_STOP }

    /** One line of the MAVLink file: the command, params 1 to 4, latitude, longitude, altitude. */
    data class Item(val command: Int, val p1: Double = 0.0, val p2: Double = 0.0, val p3: Double = 0.0,
                    val p4: Double = 0.0, val lat: Double = 0.0, val lon: Double = 0.0, val alt: Double = 0.0,
                    /** The waypoint (1-based) this item belongs to, 0 for the take-off. */
                    val waypoint: Int = 0)

    /** The items, in the order the Disco plays them. */
    fun items(): List<Item> {
        val out = mutableListOf(Item(Mav.NAV_TAKEOFF))
        waypoints.forEachIndexed { i, w ->
            val n = i + 1
            out += Item(Mav.NAV_WAYPOINT, 0.0, ACCEPT_M, 0.0, 0.0, w.point.latitude, w.point.longitude, w.altitude, n)
            w.speed?.let { out += Item(Mav.DO_CHANGE_SPEED, GROUND_SPEED, it, waypoint = n) }
            when (w.camera) {
                Camera.NONE -> {}
                Camera.VIDEO_START -> out += Item(Mav.VIDEO_START_CAPTURE, waypoint = n)
                Camera.VIDEO_STOP -> out += Item(Mav.VIDEO_STOP_CAPTURE, waypoint = n)
                // Parrot's layout: interval, count (0: until stopped), format (12: rectilinear)
                Camera.PHOTOS_START -> out += Item(Mav.IMAGE_START_CAPTURE, w.photoInterval, 0.0, PHOTO_RECTILINEAR, waypoint = n)
                Camera.PHOTOS_STOP -> out += Item(Mav.IMAGE_STOP_CAPTURE, waypoint = n)
            }
            if (w.circleSeconds > 0) out += Item(Mav.NAV_DELAY, w.circleSeconds.toDouble(), waypoint = n)
        }
        when (end) {
            End.RETURN_HOME -> out += Item(Mav.NAV_RETURN_TO_LAUNCH, waypoint = waypoints.size)
            End.LAND -> out += Item(Mav.NAV_LAND, waypoint = waypoints.size)
            End.CIRCLE -> {}
        }
        return out
    }

    /** The file uploaded to the Disco, as GroundSdk's MavlinkFiles writes it. */
    fun mavlinkFile(): String = buildString {
        append("QGC WPL 120\n")
        items().forEachIndexed { i, it ->
            append(String.format(Locale.US, "%d\t%d\t%d\t%d\t%f\t%f\t%f\t%f\t%f\t%f\t%f\t%d\n",
                i, 0, FRAME_RELATIVE, it.command, it.p1, it.p2, it.p3, it.p4, it.lat, it.lon, it.alt, 1))
        }
    }

    /** Length of the route from [home], back to it when the plan returns. */
    fun length(home: GeoPoint?): Double {
        val points = listOfNotNull(home) + waypoints.map { it.point } +
            listOfNotNull(home.takeIf { end == End.RETURN_HOME })
        return points.zipWithNext { a, b -> Geo.distance(a, b) }.sum()
    }

    /** About how long it flies, seconds: the route at each leg's speed, plus the circling. */
    fun duration(home: GeoPoint?): Double {
        var speed = CRUISE
        var t = 0.0
        var from = home
        for (w in waypoints) {
            if (from != null) t += Geo.distance(from, w.point) / speed
            w.speed?.let { speed = it }
            t += w.circleSeconds
            from = w.point
        }
        if (end == End.RETURN_HOME && home != null && from != null) t += Geo.distance(from, home) / speed
        return t
    }

    /** The waypoint farthest from [home], metres. */
    fun farthest(home: GeoPoint?): Double? =
        home?.let { h -> waypoints.maxOfOrNull { Geo.distance(h, it.point) } }

    /** What breaks the Disco's flying zone, for a warning before the start. */
    fun problems(home: GeoPoint?, maxAltitude: Double?, maxDistance: Double?, distanceLimit: Boolean): List<String> {
        val out = mutableListOf<String>()
        if (maxAltitude != null) {
            waypoints.forEachIndexed { i, w ->
                if (w.altitude > maxAltitude) out += "Waypoint ${i + 1} is above the maximum altitude (${maxAltitude.roundToInt()} m)"
            }
        }
        val far = farthest(home)
        if (distanceLimit && maxDistance != null && far != null && far > maxDistance) {
            out += "A waypoint is beyond the maximum distance (${maxDistance.roundToInt()} m)"
        }
        waypoints.forEachIndexed { i, w ->
            if (w.altitude < MIN_ALTITUDE) out += "Waypoint ${i + 1} is below ${MIN_ALTITUDE.roundToInt()} m"
        }
        if (items().size > MAX_ITEMS) out += "More than $MAX_ITEMS steps: split the plan"
        return out
    }

    /**
     * Whether the plan can start from where the Disco is ([disco]: its
     * position, else its home): a plan drawn for another field is refused,
     * one starting a long way off asks first.
     */
    fun startCheck(disco: GeoPoint?, maxDistance: Double?, distanceLimit: Boolean): StartCheck {
        val first = waypoints.firstOrNull() ?: return StartCheck.Refuse(StartCheck.Why.EMPTY)
        if (disco == null) return StartCheck.Refuse(StartCheck.Why.NO_POSITION)
        val toFirst = Geo.distance(disco, first.point)
        val farthest = farthest(disco) ?: 0.0
        return when {
            farthest > RANGE_M -> StartCheck.Refuse(StartCheck.Why.OUT_OF_RANGE, toFirst, farthest)
            distanceLimit && maxDistance != null && farthest > maxDistance ->
                StartCheck.Refuse(StartCheck.Why.BEYOND_ZONE, toFirst, farthest, maxDistance)
            toFirst > FAR_START_M -> StartCheck.Warn(toFirst)
            else -> StartCheck.Ok
        }
    }

    sealed class StartCheck {
        object Ok : StartCheck()
        /** The first waypoint is [distance] metres from the Disco. */
        data class Warn(val distance: Double) : StartCheck()
        data class Refuse(val why: Why, val toFirst: Double = 0.0, val farthest: Double = 0.0,
                          val limit: Double = 0.0) : StartCheck()
        enum class Why { EMPTY, NO_POSITION, OUT_OF_RANGE, BEYOND_ZONE }
    }

    /** MAVLink items in the file. */
    fun itemCount(): Int = items().size

    /** The last item done: the plan is over. */
    fun finished(item: Int): Boolean = waypoints.isNotEmpty() && item >= itemCount() - 1

    /** The waypoint number (1-based) of the MAVLink item executed last, null before the first. */
    fun waypointDone(item: Int): Int? = items().getOrNull(item)?.waypoint?.takeIf { it > 0 }
        ?: if (item >= itemCount()) waypoints.size.takeIf { it > 0 } else null

    /** "80 m, 15 m/s, circle 30 s, photos every 2 s". */
    fun describe(w: Waypoint): String = buildList {
        add("${w.altitude.roundToInt()} m")
        w.speed?.let { add("${it.roundToInt()} m/s") }
        if (w.circleSeconds > 0) add("circle ${w.circleSeconds} s")
        when (w.camera) {
            Camera.NONE -> {}
            Camera.VIDEO_START -> add("video on")
            Camera.VIDEO_STOP -> add("video off")
            Camera.PHOTOS_START -> add("photos every ${fmt(w.photoInterval)} s")
            Camera.PHOTOS_STOP -> add("photos off")
        }
    }.joinToString(", ")

    companion object {
        const val ACCEPT_M = 30.0
        const val MIN_ALTITUDE = 30.0
        const val DEFAULT_ALTITUDE = 80.0
        const val DEFAULT_PHOTO_INTERVAL = 2.0
        const val MIN_SPEED = 10.0
        const val MAX_SPEED = 20.0
        const val MAX_CIRCLE_S = 600
        /** The Disco's cruise speed (NAV_DEFAULT_AIRSPEED). */
        const val CRUISE = 12.0
        /** A first waypoint farther than this from the Disco asks first. */
        const val FAR_START_M = 500.0
        /** About the Disco's range with the SkyController 2: beyond, the plan is for another field. */
        const val RANGE_M = 2000.0
        /** Steps in a file; the Disco's own limit is unknown (to check on the bench). */
        const val MAX_ITEMS = 200
        const val FRAME_RELATIVE = 3
        const val GROUND_SPEED = 1.0
        const val PHOTO_RECTILINEAR = 12.0

        private fun fmt(v: Double) = if (v == v.roundToInt().toDouble()) v.roundToInt().toString() else String.format(Locale.US, "%.1f", v)

        /** The plan kept in the preferences before the plan library: "lat,lon,alt;..." and the end. */
        fun parse(points: String?, end: String?): FlightPlan {
            val wps = points.orEmpty().split(';').mapNotNull { p ->
                val f = p.split(',').mapNotNull { it.toDoubleOrNull() }
                if (f.size == 3) Waypoint(GeoPoint(f[0], f[1]), f[2]) else null
            }
            val e = End.values().firstOrNull { it.name == end } ?: End.RETURN_HOME
            return FlightPlan(wps, e)
        }
    }
}

/** MAV_CMD values used here (MAVLink common set). */
object Mav {
    const val NAV_WAYPOINT = 16
    const val NAV_RETURN_TO_LAUNCH = 20
    const val NAV_LAND = 21
    const val NAV_TAKEOFF = 22
    const val NAV_DELAY = 93
    const val DO_CHANGE_SPEED = 178
    const val IMAGE_START_CAPTURE = 2000
    const val IMAGE_STOP_CAPTURE = 2001
    const val VIDEO_START_CAPTURE = 2500
    const val VIDEO_STOP_CAPTURE = 2501
}
