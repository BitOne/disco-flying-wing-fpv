/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Moving map, track up, in a small dark square at the bottom right of the
 * HUD area, over any HUD mode: the Disco at the centre pointing up, its
 * trail, home (on the edge when beyond the range ring), north, and a range
 * ring sized to keep home in view, with the ring's size, the heading and
 * the distance home in the corners. Without a GPS position it is centred
 * on the last fix, drawn as a cross (the HUD's LAST FIX line gives its
 * coordinates). Optionally on map tiles ([tiles]: web tiles, or an offline
 * map file drawn on the phone).
 */
class MapHudView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : HudCanvasView(context, attrs) {

    private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#D0000000")
    }
    private val path = Path()
    private val clip = Path()
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Map tiles under the trail (null: none). */
    var tiles: TileLayer? = null
        set(value) {
            field = value
            invalidate()
        }

    override fun describe(model: HudModel): String {
        val ring = MapProjection.ringFor(rangeOf(model))
        return "MAP, ${HudFormat.home(model.homeDistance)}, RING ${ring.toInt()} m" +
            (model.lastFix?.takeIf { model.position == null }?.let { ", LAST FIX" } ?: "")
    }

    /** The distance the ring must cover: home, from the drone or last fix. */
    private fun rangeOf(m: HudModel): Double? {
        val c = m.mapPosition ?: return null
        val home = m.home ?: return null
        return Geo.distance(c, home)
    }

    /**
     * Tiles in the square, rotated with the map (track up): the zoom whose
     * pixels are just finer than the screen's, scaled down to it.
     */
    private fun drawTiles(
        canvas: Canvas, layer: TileLayer, center: GeoPoint, heading: Double,
        metresPerPx: Double, cx: Float, cy: Float, half: Float,
    ) {
        val z = TileMath.zoomFor(center.latitude, metresPerPx, maxZoom = layer.source.maxZoom)
        val scale = (TileMath.metresPerPixel(center.latitude, z) / metresPerPx).toFloat()
        val (gx, gy) = TileMath.pixel(center, z)
        val reach = half * 1.5f / scale
        val (x0, y0) = TileMath.tileOf(gx - reach, gy - reach)
        val (x1, y1) = TileMath.tileOf(gx + reach, gy + reach)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(-heading.toFloat())
        canvas.scale(scale, scale)
        val size = TileMath.TILE_PX.toFloat()
        for (x in x0..x1) {
            for (y in y0..y1) {
                val bmp = layer.get(z, x, y) ?: continue
                val left = (x * size - gx).toFloat()
                val top = (y * size - gy).toFloat()
                canvas.drawBitmap(bmp, null, android.graphics.RectF(left, top, left + size, top + size), tilePaint)
            }
        }
        canvas.restore()
        val (tx, ty) = TileMath.tileOf(gx, gy)
        val attribution = layer.attribution(z, tx, ty)
        if (attribution.isNotEmpty()) {
            val small = text.textSize
            text.textSize = small * 0.5f
            text.color = HUD_COLOR
            text.textAlign = Paint.Align.CENTER
            canvas.drawText(attribution, cx, cy + half - text.textSize * 1.6f, text)
            text.textSize = small
        }
    }

    override fun drawHud(canvas: Canvas) {
        scalePaints(0.035f)
        val side = min(w, h) * SIZE
        val margin = min(w, h) * MARGIN
        canvas.save()
        canvas.translate(w - side - margin, h - side - margin)
        val corner = side * 0.06f
        canvas.drawRoundRect(0f, 0f, side, side, corner, corner, box)
        clip.reset()
        clip.addRoundRect(0f, 0f, side, side, corner, corner, Path.Direction.CW)
        canvas.clipPath(clip)
        drawMap(canvas, side)
        canvas.restore()
    }

    /** The map in a [side] x [side] square at the origin, already clipped to it. */
    private fun drawMap(canvas: Canvas, side: Float) {
        val m = model
        val cx = side / 2f
        val cy = side / 2f
        val r = side * 0.40f
        val pad = text.textSize * 0.4f
        val center = m.mapPosition
        text.textAlign = Paint.Align.CENTER
        if (center == null) {
            text.color = WARNING_COLOR
            canvas.drawText("NO POSITION", cx, cy + text.textSize / 3, text)
            return
        }
        val lost = m.position == null
        val heading = if (lost) 0.0 else m.heading ?: 0.0
        val ringMetres = MapProjection.ringFor(rangeOf(m))
        val proj = MapProjection(center, heading, r / ringMetres)

        tiles?.let { drawTiles(canvas, it, center, heading, ringMetres / r, cx, cy, side / 2f) }

        line.color = HUD_COLOR
        canvas.drawCircle(cx, cy, r, line)
        canvas.drawCircle(cx, cy, r / 2, line)

        text.color = HUD_COLOR
        val north = proj.project(GeoPoint(center.latitude + 1.0, center.longitude))
        val nd = hypot(north.first, north.second)
        canvas.drawText("N", cx + (north.first / nd * r).toFloat(),
            cy + (north.second / nd * r).toFloat() + text.textSize / 3, text)

        if (m.trail.size >= 2) {
            path.reset()
            m.trail.forEachIndexed { i, p ->
                val (x, y) = proj.project(p)
                if (i == 0) path.moveTo(cx + x.toFloat(), cy + y.toFloat())
                else path.lineTo(cx + x.toFloat(), cy + y.toFloat())
            }
            canvas.drawPath(path, line)
        }

        m.home?.let { home ->
            var (x, y) = proj.project(home)
            val d = hypot(x, y)
            if (d > r) {
                x = x / d * r
                y = y / d * r
            }
            val hx = cx + x.toFloat()
            val hy = cy + y.toFloat()
            fill.color = HUD_COLOR
            canvas.drawCircle(hx, hy, text.textSize * 0.7f, fill)
            text.color = Color.BLACK
            canvas.drawText("H", hx, hy + text.textSize / 3, text)
        }

        val s = text.textSize * 0.7f
        if (lost) {
            line.color = WARNING_COLOR
            canvas.drawLine(cx - s, cy - s, cx + s, cy + s, line)
            canvas.drawLine(cx - s, cy + s, cx + s, cy - s, line)
            line.color = HUD_COLOR
        } else {
            path.reset()
            path.moveTo(cx, cy - s * 1.4f)
            path.lineTo(cx + s, cy + s)
            path.lineTo(cx, cy + s * 0.4f)
            path.lineTo(cx - s, cy + s)
            path.close()
            fill.color = HUD_COLOR
            canvas.drawPath(path, fill)
        }

        text.color = HUD_COLOR
        text.textAlign = Paint.Align.LEFT
        canvas.drawText(String.format(Locale.US, "%d m", ringMetres.toInt()), pad, pad + text.textSize, text)
        canvas.drawText(HudFormat.home(m.homeDistance), pad, side - pad, text)
        if (!lost && m.heading != null) {
            text.textAlign = Paint.Align.RIGHT
            canvas.drawText(HudTape.heading(m.heading), side - pad, pad + text.textSize, text)
        }
    }

    private companion object {
        const val SIZE = 0.42f
        const val MARGIN = 0.02f
    }
}
