/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Minimal HUD: air speed large at the bottom left (ground speed under it),
 * height large at the bottom right, a faint ring around the centre with an
 * arrow to home (its distance beside it) and an arrow where the wind
 * blows. The flying state at the top left; the Disco's battery at the top
 * right, with the controller, Wi-Fi and GPS under it as small coloured
 * icons whose numbers only show when something is wrong, and the time
 * home. Sized from the area's height.
 */
class MinimalHudView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : HudCanvasView(context, attrs) {

    private val arrow = Path()
    private var s = 1f

    override fun describe(model: HudModel): String =
        "HUD MINIMAL, ${HudFormat.battery("BAT", model.battery)}, ${HudFormat.home(model.homeDistance)}, " +
            HudFormat.stateLine(model.connected, model.flyingState) +
            (model.lastFix?.takeIf { model.position == null }?.let { ", LAST FIX" } ?: "")

    override fun drawHud(canvas: Canvas) {
        scalePaints(0.03f)
        s = unit
        val m = model
        val margin = 48 * s
        if (m.connected) {
            drawHorizon(canvas, m, h * 0.7f)
            drawAircraft(canvas, 175 * s)
            drawRing(canvas, m)
        }
        drawState(canvas, m, margin)
        drawSystems(canvas, m, w - margin)
        drawSpeed(canvas, m, margin)
        drawHeight(canvas, m, w - margin)
    }

    private fun drawState(canvas: Canvas, m: HudModel, x: Float) {
        val color = if (m.connected) HUD_COLOR else ACT_COLOR
        drawIcon(canvas, HudStyle.stateIcon(m.connected, m.flyingState), x + 20 * s, 56 * s, 40 * s, color)
        drawLabel(canvas, HudFormat.stateLine(m.connected, m.flyingState), x + 54 * s, 70 * s, 30 * s, color = color)
    }

    /** Battery at the top right, the other systems and the time home under it. */
    private fun drawSystems(canvas: Canvas, m: HudModel, right: Float) {
        val battery = HudStyle.batteryLevel(m.battery, m.estimate.homeBattery)
        val valueWidth = drawValue(canvas, m.battery?.toString() ?: HudFormat.UNKNOWN, "%", right, 72 * s, 40 * s,
            Paint.Align.RIGHT, levelColor(battery))
        val bw = 110 * s
        val gaugeRight = right - valueWidth - 26 * s
        drawBattery(canvas, gaugeRight - bw, 42 * s, bw, 38 * s, m.battery, m.estimate.homeBattery)
        drawIcon(canvas, HudIcon.WING, gaugeRight - bw - 34 * s, 61 * s, 40 * s)

        val y = 126 * s
        val iconY = y - 9 * s
        var x = right
        HudStyle.homeLine(m.estimate)?.let {
            val color = levelColor(HudStyle.homeLevel(m.estimate))
            val minutes = it.substringBefore(" home")
            x -= drawLabel(canvas, minutes, x, y, 26 * s, Paint.Align.RIGHT, color) + 8 * s
            drawIcon(canvas, HudIcon.CLOCK, x - 13 * s, iconY, 26 * s, color)
            x -= 26 * s + 30 * s
        }
        val gps = HudStyle.gpsLevel(m.gpsFixed)
        if (gps != HudLevel.FINE) {
            x -= drawLabel(canvas, HudFormat.UNKNOWN, x, y, 26 * s, Paint.Align.RIGHT, levelColor(gps)) + 6 * s
        }
        drawIcon(canvas, HudIcon.SATELLITE, x - 15 * s, iconY, 30 * s, quiet(gps))
        x -= 30 * s + 18 * s
        val link = HudStyle.linkLevel(m.connected, m.rssi)
        if (link != HudLevel.FINE && m.rssi != null) {
            x -= drawLabel(canvas, m.rssi.toString(), x, y, 26 * s, Paint.Align.RIGHT, levelColor(link)) + 6 * s
        }
        val barsWidth = 28 * s * 0.84f
        drawBars(canvas, x - barsWidth, iconY - 14 * s, 28 * s, if (m.connected) HudStyle.signalBars(m.rssi) else 0,
            quiet(link))
        x -= barsWidth + 20 * s
        val rc = HudStyle.controllerLevel(m.rcBattery)
        if (rc != HudLevel.FINE) {
            x -= drawLabel(canvas, "${m.rcBattery} %", x, y, 26 * s, Paint.Align.RIGHT, levelColor(rc)) + 6 * s
        }
        drawIcon(canvas, HudIcon.CONTROLLER, x - 15 * s, iconY, 30 * s, quiet(rc))
    }

    /** Green while fine, else amber or red: the icon alone says it. */
    private fun quiet(level: HudLevel): Int = if (level == HudLevel.FINE) OK_COLOR else levelColor(level)

    private fun drawSpeed(canvas: Canvas, m: HudModel, x: Float) {
        val air = m.airSpeed
        val bottom = h - 48 * s
        drawIcon(canvas, if (air != null) HudIcon.AIR_SPEED else HudIcon.GROUND_SPEED, x + 20 * s, bottom - 120 * s, 40 * s)
        drawValue(canvas, HudStyle.number(air ?: m.groundSpeed), "m/s", x, bottom - 42 * s, 84 * s)
        if (air != null) {
            drawIcon(canvas, HudIcon.GROUND_SPEED, x + 14 * s, bottom - 9 * s, 28 * s)
            drawValue(canvas, HudStyle.number(m.groundSpeed), "m/s", x + 38 * s, bottom, 28 * s)
        }
    }

    private fun drawHeight(canvas: Canvas, m: HudModel, right: Float) {
        val mapTop = if (mapShown) min(w, h) * (MapHudView.SIZE + MapHudView.MARGIN) + 20 * s else 0f
        val bottom = h - 48 * s - mapTop
        drawIcon(canvas, HudIcon.ALTITUDE, right - 20 * s, bottom - 120 * s, 40 * s)
        drawValue(canvas, HudStyle.number(m.altitude), "m", right, bottom - 42 * s, 84 * s, Paint.Align.RIGHT)
    }

    /** The ring: home arrow and distance, wind arrow and speed. Angles from straight ahead, clockwise. */
    private fun drawRing(canvas: Canvas, m: HudModel) {
        val cx = w / 2
        val cy = h / 2
        val r = 170 * s
        line.color = HUD_COLOR
        line.alpha = 70
        canvas.drawCircle(cx, cy, r, line)
        line.alpha = 255
        m.homeRelativeBearing?.let { rel ->
            val a = Math.toRadians(rel)
            val x = cx + r * sin(a).toFloat()
            val y = cy - r * cos(a).toFloat()
            fill.color = OK_COLOR
            drawArrow(canvas, x, y, rel.toFloat(), 18 * s)
            val lx = cx + (r + 70 * s) * sin(a).toFloat()
            val ly = cy - (r + 70 * s) * cos(a).toFloat()
            drawIcon(canvas, HudIcon.HOME, lx, ly - 14 * s, 30 * s, OK_COLOR)
            val (d, unit) = HudStyle.distance(m.homeDistance)
            drawValue(canvas, d, unit, lx, ly + 22 * s, 24 * s, Paint.Align.CENTER, OK_COLOR)
        }
        val wind = m.estimate.windSpeed
        val to = HudStyle.windTo(m.estimate.windFrom, m.heading)
        if (wind != null && to != null && wind >= FlightEstimator.CALM) {
            val a = Math.toRadians(to)
            val x = cx + (r + 8 * s) * sin(a).toFloat()
            val y = cy - (r + 8 * s) * cos(a).toFloat()
            val color = if (m.estimate.strongWind || m.estimate.windBlocksHome) WATCH_COLOR else HUD_COLOR
            canvas.save()
            canvas.rotate(to.toFloat(), x, y)
            line.color = color
            val l = 22 * s
            canvas.drawLine(x, y + l, x, y - l, line)
            canvas.drawLine(x - 9 * s, y - l + 10 * s, x, y - l, line)
            canvas.drawLine(x + 9 * s, y - l + 10 * s, x, y - l, line)
            canvas.restore()
            line.color = HUD_COLOR
            drawValue(canvas, Math.round(wind).toString(), "m/s", x + 26 * s, y + 34 * s, 24 * s, color = color)
        }
    }

    /** A filled arrow at ([x], [y]) pointing [degrees] clockwise from up. */
    private fun drawArrow(canvas: Canvas, x: Float, y: Float, degrees: Float, size: Float) {
        canvas.save()
        canvas.rotate(degrees, x, y)
        arrow.reset()
        arrow.moveTo(x, y - size * 1.3f)
        arrow.lineTo(x + size, y + size * 0.6f)
        arrow.lineTo(x, y + size * 0.15f)
        arrow.lineTo(x - size, y + size * 0.6f)
        arrow.close()
        canvas.drawPath(arrow, fill)
        canvas.restore()
    }
}
