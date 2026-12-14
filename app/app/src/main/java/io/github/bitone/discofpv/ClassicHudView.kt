/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import kotlin.math.ceil

/**
 * Classic HUD: one row along the top. On the left, air speed (ground speed
 * under it), height and distance home; in the middle, a heading strip with
 * home and the wind on it; on the right, the Disco's battery (with what the
 * way home needs marked on it), the controller's battery, the Wi-Fi signal
 * and the GPS, the time home under them. At the bottom left, the flying
 * state in a pill, then the recording time or the free storage, and the
 * camera tilt. A light horizon and the aircraft mark in the middle. Sized
 * from the area's height, so it works full screen and in the headset. In
 * a narrow area (the headset) the heading strip goes under the top row and
 * the time home to the bottom right.
 */
class ClassicHudView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : HudCanvasView(context, attrs) {

    override fun describe(model: HudModel): String = listOfNotNull(
        HudFormat.stateLine(model.connected, model.flyingState),
        HudFormat.altitude(model.altitude),
        HudFormat.airSpeed(model.airSpeed),
        HudFormat.groundSpeed(model.groundSpeed),
        HudFormat.home(model.homeDistance),
        HudFormat.battery("BAT", model.battery),
        HudFormat.battery("RC", model.rcBattery),
        HudFormat.link(model.rssi),
        HudFormat.gps(model.gpsFixed, model.satellites),
        HudFormat.record(model.recordingSinceMs, System.currentTimeMillis(), model.storageFree),
        FlightEstimator.windText(model.estimate.windSpeed, model.estimate.windFrom),
        FlightEstimator.homeText(model.estimate.homeSeconds, model.estimate.homeBattery, model.estimate.spare),
        HudAlerts.camera(model.cameraTilt, model.cameraPan),
    ).joinToString(", ")

    private var s = 1f
    private val pointer = Path()

    override fun drawHud(canvas: Canvas) {
        scalePaints(0.03f)
        s = unit
        val m = model
        if (m.connected) {
            drawHorizon(canvas, m, h * 0.7f)
            drawAircraft(canvas, 175 * s)
        }
        val margin = 48 * s
        val leftEnd = drawFlightData(canvas, m, margin)
        val narrow = w / s < NARROW_UNITS
        val rightStart = drawSystems(canvas, m, w - margin, 74 * s, homeBelow = !narrow)
        if (narrow) {
            drawHeadingStrip(canvas, m, margin, w - margin, 130 * s)
        } else {
            drawHeadingStrip(canvas, m, leftEnd, rightStart, 28 * s)
        }
        drawBottomRow(canvas, m, margin)
        if (m.recordingSinceMs != null) postInvalidateDelayed(1000)
    }

    /** Speed, height, distance home, from [x]; returns where they end. */
    private fun drawFlightData(canvas: Canvas, m: HudModel, x0: Float): Float {
        val y = 74 * s
        val size = 44 * s
        val iconSize = 40 * s
        val gap = 56 * s
        var x = x0
        val main = m.airSpeed ?: m.groundSpeed
        drawIcon(canvas, if (m.airSpeed != null) HudIcon.AIR_SPEED else HudIcon.GROUND_SPEED, x + iconSize / 2, y - 14 * s, iconSize)
        var width = drawValue(canvas, HudStyle.number(main), "m/s", x + iconSize + 10 * s, y, size)
        if (m.airSpeed != null) {
            drawIcon(canvas, HudIcon.GROUND_SPEED, x + 15 * s, y + 29 * s, 30 * s)
            drawValue(canvas, HudStyle.number(m.groundSpeed), "m/s", x + 44 * s, y + 40 * s, 28 * s)
        }
        x += iconSize + 10 * s + width + gap
        drawIcon(canvas, HudIcon.ALTITUDE, x + iconSize / 2, y - 14 * s, iconSize)
        width = drawValue(canvas, HudStyle.number(m.altitude), "m", x + iconSize + 8 * s, y, size)
        x += iconSize + 8 * s + width + gap
        val (distance, unit) = HudStyle.distance(m.homeDistance)
        drawIcon(canvas, HudIcon.HOME, x + iconSize / 2, y - 14 * s, iconSize)
        width = drawValue(canvas, distance, unit, x + iconSize + 10 * s, y, size)
        return x + iconSize + 10 * s + width
    }

    /**
     * Battery, controller, Wi-Fi, GPS, ending at [right], baseline [y], the
     * time home under them ([homeBelow]) or at the bottom right; returns
     * where they start.
     */
    private fun drawSystems(canvas: Canvas, m: HudModel, right: Float, y: Float, homeBelow: Boolean): Float {
        val size = 40 * s
        val iconSize = 40 * s
        val iconY = y - 14 * s
        var x = right
        val gps = HudStyle.gpsLevel(m.gpsFixed)
        val satellites = if (m.gpsFixed == true) (m.satellites ?: 0).toString() else HudFormat.UNKNOWN
        x -= drawValue(canvas, satellites, "", x, y, size, Paint.Align.RIGHT, levelColor(gps)) + 8 * s
        drawIcon(canvas, HudIcon.SATELLITE, x - iconSize / 2, iconY, iconSize, levelColor(gps))
        x -= iconSize + 22 * s
        val link = HudStyle.linkLevel(m.connected, m.rssi)
        val barsWidth = 38 * s * 0.84f
        drawBars(canvas, x - barsWidth, iconY - 19 * s, 38 * s, if (m.connected) HudStyle.signalBars(m.rssi) else 0,
            levelColor(link))
        x -= barsWidth + 28 * s
        val rc = HudStyle.controllerLevel(m.rcBattery)
        x -= drawValue(canvas, m.rcBattery?.toString() ?: HudFormat.UNKNOWN, "", x, y, size, Paint.Align.RIGHT,
            levelColor(rc)) + 8 * s
        drawIcon(canvas, HudIcon.CONTROLLER, x - iconSize / 2, iconY, iconSize, levelColor(rc))
        x -= iconSize + 26 * s
        val battery = HudStyle.batteryLevel(m.battery, m.estimate.homeBattery)
        x -= drawValue(canvas, m.battery?.toString() ?: HudFormat.UNKNOWN, "", x, y, size, Paint.Align.RIGHT,
            levelColor(battery)) + 14 * s
        val bw = 96 * s
        drawBattery(canvas, x - bw - 8 * s, iconY - 18 * s, bw, 36 * s, m.battery, m.estimate.homeBattery)
        x -= bw + 18 * s
        drawIcon(canvas, HudIcon.WING, x - iconSize / 2, iconY, iconSize)
        val start = x - iconSize
        HudStyle.homeLine(m.estimate)?.let {
            val color = levelColor(HudStyle.homeLevel(m.estimate))
            val lineY = if (homeBelow) y + 40 * s else h - 50 * s
            val width = drawLabel(canvas, it, right, lineY, 26 * s, Paint.Align.RIGHT, color)
            drawIcon(canvas, HudIcon.CLOCK, right - width - 20 * s, lineY - 9 * s, 28 * s, color)
        }
        return start
    }

    /** Heading strip between [left] and [right], its top at [y], with home and the wind on it. */
    private fun drawHeadingStrip(canvas: Canvas, m: HudModel, left: Float, right: Float, y: Float) {
        val heading = m.heading ?: return
        val cx = w / 2
        val half = minOf(310 * s, cx - left - 60 * s, right - cx - 60 * s)
        if (half < 120 * s) return
        val span = 45.0
        val pxPerDeg = half / span
        line.color = HUD_COLOR
        var d = ceil((heading - span) / 5).toInt() * 5
        while (d <= heading + span) {
            val x = (cx + (d - heading) * pxPerDeg).toFloat()
            val major = ((d % 30) + 30) % 30 == 0
            line.alpha = if (major) 240 else 150
            canvas.drawLine(x, y, x, y + (if (major) 22 else 11) * s, line)
            if (major) {
                val label = HudStyle.headingLabel(d)
                drawLabel(canvas, label, x, y + 56 * s, 30 * s, Paint.Align.CENTER)
            }
            d += 5
        }
        line.alpha = 255
        fill.color = HUD_COLOR
        val p = pointer
        p.reset()
        p.moveTo(cx - 12 * s, y - 16 * s)
        p.lineTo(cx, y - 2 * s)
        p.lineTo(cx + 12 * s, y - 16 * s)
        p.close()
        canvas.drawPath(p, fill)
        m.homeRelativeBearing?.let { rel ->
            val x = (cx + rel.coerceIn(-span, span) * pxPerDeg).toFloat()
            drawIcon(canvas, HudIcon.HOME, x, y + 90 * s, 40 * s, OK_COLOR)
        }
        val wind = m.estimate.windSpeed
        val from = m.estimate.windFrom
        if (wind != null && from != null && wind >= FlightEstimator.CALM) {
            val rel = Geo.normalize180(from - heading)
            val x = (cx + rel.coerceIn(-span, span) * pxPerDeg).toFloat()
            val color = if (m.estimate.strongWind || m.estimate.windBlocksHome) WATCH_COLOR else HUD_COLOR
            drawIcon(canvas, HudIcon.WIND, x, y + 90 * s, 32 * s, color)
            drawValue(canvas, Math.round(wind).toString(), "", x + 22 * s, y + 100 * s, 26 * s, color = color)
        }
    }

    /** State pill, then recording time or free storage, then the camera tilt. */
    private fun drawBottomRow(canvas: Canvas, m: HudModel, x0: Float) {
        val pillHeight = 68 * s
        val top = h - 40 * s - pillHeight
        val stateColor = if (m.connected) HUD_COLOR else ACT_COLOR
        var x = x0 + drawPill(canvas, HudStyle.stateIcon(m.connected, m.flyingState),
            HudFormat.stateLine(m.connected, m.flyingState), x0, top, pillHeight, CHIP_COLOR, stateColor) + 36 * s
        val y = top + pillHeight / 2 + 12 * s
        val since = m.recordingSinceMs
        if (since != null) {
            fill.color = REC_COLOR
            canvas.drawCircle(x + 13 * s, y - 12 * s, 13 * s, fill)
            x += 36 * s + drawValue(canvas, HudStyle.recordTime(since, System.currentTimeMillis()), "", x + 36 * s, y, 34 * s)
        } else if (m.storageFree != null) {
            val low = m.storageFree < HudFormat.LOW_STORAGE_BYTES
            val color = if (low) WATCH_COLOR else HUD_COLOR
            drawIcon(canvas, HudIcon.STORAGE, x + 17 * s, y - 12 * s, 34 * s, color)
            x += 44 * s + drawValue(canvas, HudStyle.storage(m.storageFree).removeSuffix(" GB"), "GB", x + 44 * s, y,
                30 * s, color = color)
        }
        HudAlerts.camera(m.cameraTilt, m.cameraPan)?.let {
            x += 36 * s
            drawIcon(canvas, HudIcon.CAMERA, x + 18 * s, y - 12 * s, 36 * s)
            drawValue(canvas, it.removePrefix("TILT "), "", x + 46 * s, y, 30 * s)
        }
    }

    private companion object {
        const val NARROW_UNITS = 2000f
        val REC_COLOR: Int = android.graphics.Color.parseColor("#FF3B30")
    }
}
