/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import java.util.Locale
import kotlin.math.roundToInt

/** The HUD's icons (drawn by HudIcons). */
enum class HudIcon {
    WING, CONTROLLER, SATELLITE, HOME, ALTITUDE, AIR_SPEED, GROUND_SPEED, WIND, CLOCK,
    CIRCLING, CAMERA, STORAGE, EXPOSURE, NO_LINK, RETURN_HOME, WARNING, LANDED, LANDING,
}

/** How much a value needs the pilot: white when fine, amber to watch, red to act now. */
enum class HudLevel { FINE, WATCH, ACT }

/**
 * The HUD's choices of icon, level and short text, independent of Android
 * and the SDK (unit-tested).
 */
object HudStyle {
    const val HOME_MARGIN_PERCENT = 10

    const val CRITICAL_BATTERY_PERCENT = 10

    /** The Disco's battery against what the way home needs ([homePercent], null when unknown). */
    fun batteryLevel(percent: Int?, homePercent: Int?): HudLevel = when {
        percent == null -> HudLevel.FINE
        homePercent != null && percent <= homePercent -> HudLevel.ACT
        percent <= CRITICAL_BATTERY_PERCENT -> HudLevel.ACT
        homePercent != null && percent <= homePercent + HOME_MARGIN_PERCENT -> HudLevel.WATCH
        HudFormat.isLowBattery(percent) -> HudLevel.WATCH
        else -> HudLevel.FINE
    }

    /** The controller's battery. */
    fun controllerLevel(percent: Int?): HudLevel = when {
        percent == null -> HudLevel.FINE
        percent <= CRITICAL_BATTERY_PERCENT -> HudLevel.ACT
        HudFormat.isLowBattery(percent) -> HudLevel.WATCH
        else -> HudLevel.FINE
    }

    /** Signal bars, 0 to 4, from the Disco's Wi-Fi signal (dBm). */
    fun signalBars(rssi: Int?): Int = when {
        rssi == null -> 0
        rssi >= -60 -> 4
        rssi >= -70 -> 3
        rssi >= HudAlerts.WEAK_RSSI -> 2
        else -> 1
    }

    fun linkLevel(connected: Boolean, rssi: Int?): HudLevel = when {
        !connected -> HudLevel.ACT
        HudFormat.isWeakLink(rssi) -> HudLevel.WATCH
        else -> HudLevel.FINE
    }

    fun gpsLevel(fixed: Boolean?): HudLevel = if (fixed == false) HudLevel.ACT else HudLevel.FINE

    /** The way home's line: "3 min home, spare 47 %"; null when unknown. */
    fun homeLine(e: FlightEstimator.Estimate): String? {
        val seconds = e.homeSeconds ?: return null
        val min = (seconds / 60).roundToInt()
        val time = if (min < 1) "<1 min" else "$min min"
        return when {
            e.spare != null -> "$time home, spare ${e.spare} %"
            e.homeBattery != null -> "$time home, needs ${e.homeBattery} %"
            else -> "$time home"
        }
    }

    fun homeLevel(e: FlightEstimator.Estimate): HudLevel = when {
        e.tooLow -> HudLevel.ACT
        e.goHome -> HudLevel.WATCH
        else -> HudLevel.FINE
    }

    /** The flying state's icon. */
    fun stateIcon(connected: Boolean, flyingState: String?): HudIcon = when {
        !connected -> HudIcon.NO_LINK
        flyingState == "LANDED" -> HudIcon.LANDED
        flyingState == "TAKING_OFF" -> HudIcon.ALTITUDE
        flyingState == "LANDING" -> HudIcon.LANDING
        flyingState == "WAITING" -> HudIcon.CIRCLING
        flyingState == "EMERGENCY" || flyingState == "EMERGENCY_LANDING" -> HudIcon.WARNING
        else -> HudIcon.WING
    }

    /** A warning's level, from its text (HudAlerts). */
    fun alertLevel(text: String): HudLevel = when {
        text == "RADIO ON" -> HudLevel.FINE
        text.startsWith("RETURN HOME") -> HudLevel.WATCH
        text in ACT_ALERTS || text.startsWith("LAST FIX") -> HudLevel.ACT
        else -> HudLevel.WATCH
    }

    /** A warning's icon, from its text. */
    fun alertIcon(text: String): HudIcon = when {
        text.startsWith("RETURN HOME") -> HudIcon.RETURN_HOME
        text.startsWith("RADIO") -> HudIcon.CONTROLLER
        text == HudAlerts.WIND_BLOCKS_HOME || text == HudAlerts.STRONG_WIND -> HudIcon.WIND
        text == HudAlerts.BATTERY_TOO_LOW || text == HudAlerts.GO_HOME -> HudIcon.HOME
        text == "GPS LOST" || text.startsWith("LAST FIX") -> HudIcon.SATELLITE
        text == "WEAK LINK" || text == HudFormat.LINK_LOST -> HudIcon.NO_LINK
        text.contains("VIDEO") -> HudIcon.CAMERA
        else -> HudIcon.WARNING
    }

    private val ACT_ALERTS = setOf(
        "MOTOR CUT OUT", "MOTOR ERROR", "EMERGENCY", "AUTO LANDING", "RADIO LOST", "GPS LOST",
        HudAlerts.WIND_BLOCKS_HOME, HudAlerts.BATTERY_TOO_LOW, HudFormat.LINK_LOST,
    )

    /** GroundSdk's CameraEvCompensation name as a value: "EV_MINUS_0_67" is -0.67. */
    fun ev(name: String?): Double? {
        val m = name?.let { EV_NAME.matchEntire(it) } ?: return null
        val sign = if (m.groupValues[1] == "MINUS_") -1 else 1
        val whole = m.groupValues[2].toDouble()
        val fraction = m.groupValues[3].takeIf { it.isNotEmpty() }?.let { "0.$it".toDouble() } ?: 0.0
        return sign * (whole + fraction)
    }

    private val EV_NAME = Regex("EV_(MINUS_|PLUS_)?(\\d+)(?:_(\\d+))?")

    /** "+0.3 EV", "0.0 EV", "-1.7 EV". */
    fun evText(ev: Double): String {
        val v = String.format(Locale.US, "%.1f", ev)
        return (if (ev > 0.05) "+$v" else if (ev < -0.05) v else "0.0") + " EV"
    }

    /** Recording time: "01:12", "1:02:03". */
    fun recordTime(sinceMs: Long, nowMs: Long): String {
        val s = ((nowMs - sinceMs) / 1000).coerceAtLeast(0)
        return if (s < 3600) String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
        else String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    }

    /** Free storage: "29.4 GB". */
    fun storage(freeBytes: Long?): String =
        freeBytes?.let { String.format(Locale.US, "%.1f GB", it / 1e9) } ?: HudFormat.UNKNOWN

    /** Heading tape label: N, E, S, W, else tens of degrees ("24" for 240). */
    fun headingLabel(degrees: Int): String = when (val d = ((degrees % 360) + 360) % 360) {
        0 -> "N"
        90 -> "E"
        180 -> "S"
        270 -> "W"
        else -> (d / 10).toString()
    }

    /**
     * Where the wind blows to, relative to the nose, degrees in (-180, 180]:
     * 0 straight ahead (a tailwind). Null without wind or heading.
     */
    fun windTo(windFrom: Double?, heading: Double?): Double? {
        if (windFrom == null || heading == null) return null
        return Geo.normalize180(windFrom + 180 - heading)
    }

    /** A speed or height readout: one decimal under 10, whole above. */
    fun number(v: Double?): String = when {
        v == null || !v.isFinite() -> HudFormat.UNKNOWN
        kotlin.math.abs(v) < 10 -> String.format(Locale.US, "%.1f", v)
        else -> v.roundToInt().toString()
    }

    /** Distance as value and unit: ("420", "m"), ("1.8", "km"). */
    fun distance(metres: Double?): Pair<String, String> = when {
        metres == null || !metres.isFinite() -> HudFormat.UNKNOWN to "m"
        metres < 1000 -> metres.roundToInt().toString() to "m"
        else -> String.format(Locale.US, "%.1f", metres / 1000) to "km"
    }
}
