/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Line icons of the HUD, drawn as paths on a 24 x 24 grid and scaled to
 * the size asked for. Each path is built once.
 */
object HudIcons {
    private const val GRID = 24f

    /** Stroke width on the 24 grid. */
    private const val STROKE = 1.9f

    private val paths = HashMap<HudIcon, Path>()
    private val scaled = Path()
    private val matrix = Matrix()

    /** Draws [icon] centred on ([cx], [cy]), [size] pixels wide, with [paint]'s colour and shadow. */
    fun draw(canvas: Canvas, icon: HudIcon, cx: Float, cy: Float, size: Float, paint: Paint) {
        val s = size / GRID
        matrix.setScale(s, s)
        matrix.postTranslate(cx - size / 2, cy - size / 2)
        paths.getOrPut(icon) { build(icon) }.transform(matrix, scaled)
        val style = paint.style
        val width = paint.strokeWidth
        val cap = paint.strokeCap
        val join = paint.strokeJoin
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = STROKE * s
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(scaled, paint)
        paint.style = style
        paint.strokeWidth = width
        paint.strokeCap = cap
        paint.strokeJoin = join
    }

    private fun build(icon: HudIcon): Path = Path().apply {
        when (icon) {
            HudIcon.WING -> wing()
            HudIcon.CONTROLLER -> {
                addRoundRect(RectF(2.5f, 9f, 21.5f, 19f), 4f, 4f, Path.Direction.CW)
                addCircle(8f, 14f, 1.7f, Path.Direction.CW)
                addCircle(16f, 14f, 1.7f, Path.Direction.CW)
                line(6f, 9f, 5f, 4.5f)
                line(18f, 9f, 19f, 4.5f)
            }
            HudIcon.SATELLITE -> {
                val body = Path().apply {
                    addRoundRect(RectF(9.5f, 9f, 14.5f, 15f), 1f, 1f, Path.Direction.CW)
                    addRect(RectF(2f, 10f, 8f, 14f), Path.Direction.CW)
                    addRect(RectF(16f, 10f, 22f, 14f), Path.Direction.CW)
                    line(8f, 12f, 9.5f, 12f)
                    line(14.5f, 12f, 16f, 12f)
                }
                body.transform(Matrix().apply { setRotate(45f, 12f, 12f) })
                addPath(body)
                moveTo(15.5f, 20f)
                quadTo(20f, 20f, 20f, 15.5f)
            }
            HudIcon.HOME -> house()
            HudIcon.RETURN_HOME -> {
                moveTo(3.5f, 11.5f); lineTo(12f, 4f); lineTo(20.5f, 11.5f)
                moveTo(6f, 9.5f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 9.5f)
                line(15f, 15f, 9.5f, 15f)
                moveTo(11.5f, 13f); lineTo(9.5f, 15f); lineTo(11.5f, 17f)
            }
            HudIcon.ALTITUDE -> {
                line(12f, 18f, 12f, 4f)
                moveTo(7.5f, 8.5f); lineTo(12f, 4f); lineTo(16.5f, 8.5f)
                line(3f, 21f, 21f, 21f)
            }
            HudIcon.LANDING -> {
                line(12f, 4f, 12f, 18f)
                moveTo(7.5f, 13.5f); lineTo(12f, 18f); lineTo(16.5f, 13.5f)
                line(3f, 21f, 21f, 21f)
            }
            HudIcon.AIR_SPEED -> dial(14f)
            HudIcon.GROUND_SPEED -> {
                dial(12f)
                var x = 3f
                while (x < 21f) {
                    line(x, 21f, x + 2.5f, 21f)
                    x += 4.6f
                }
            }
            HudIcon.WIND -> {
                line(4f, 3f, 4f, 21f)
                moveTo(4f, 5f); lineTo(20f, 8f); lineTo(20f, 12f); lineTo(4f, 15f); close()
                line(9.5f, 6f, 9.5f, 14f)
                line(15f, 7f, 15f, 13f)
            }
            HudIcon.CLOCK -> {
                addCircle(12f, 12f, 8.5f, Path.Direction.CW)
                moveTo(12f, 7f); lineTo(12f, 12f); lineTo(15.5f, 14f)
            }
            HudIcon.CIRCLING -> {
                addArc(RectF(5f, 5f, 19f, 19f), 0f, 300f)
                moveTo(15.8f, 2.5f); lineTo(15.8f, 6.2f); lineTo(19.5f, 6.2f)
            }
            HudIcon.CAMERA -> {
                addRoundRect(RectF(3f, 7f, 16f, 17f), 2f, 2f, Path.Direction.CW)
                moveTo(16f, 10.5f); lineTo(21f, 7.5f); lineTo(21f, 16.5f); lineTo(16f, 13.5f)
            }
            HudIcon.STORAGE -> {
                addRoundRect(RectF(5f, 3f, 19f, 21f), 2f, 2f, Path.Direction.CW)
                line(9f, 3f, 9f, 7f)
                line(12f, 3f, 12f, 7f)
                line(15f, 3f, 15f, 7f)
            }
            HudIcon.EXPOSURE -> {
                addCircle(12f, 12f, 4.5f, Path.Direction.CW)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val c = kotlin.math.cos(a).toFloat()
                    val s = kotlin.math.sin(a).toFloat()
                    line(12f + 7f * c, 12f + 7f * s, 12f + 9.5f * c, 12f + 9.5f * s)
                }
            }
            HudIcon.NO_LINK -> {
                line(4f, 20f, 4f, 17f)
                line(9f, 20f, 9f, 13f)
                line(14f, 20f, 14f, 9f)
                line(19f, 20f, 19f, 5f)
                line(3f, 4f, 21f, 21f)
            }
            HudIcon.WARNING -> {
                moveTo(12f, 3.5f); lineTo(21.5f, 20f); lineTo(2.5f, 20f); close()
                line(12f, 9.5f, 12f, 14f)
                addCircle(12f, 17f, 0.6f, Path.Direction.CW)
            }
            HudIcon.LANDED -> {
                wing(-2f)
                line(2f, 20.5f, 22f, 20.5f)
            }
        }
    }

    private fun Path.line(x0: Float, y0: Float, x1: Float, y1: Float) {
        moveTo(x0, y0)
        lineTo(x1, y1)
    }

    private fun Path.wing(dy: Float = 0f) {
        moveTo(12f, 5f + dy)
        lineTo(22.5f, 15.5f + dy)
        lineTo(20f, 17.5f + dy)
        lineTo(12f, 13f + dy)
        lineTo(4f, 17.5f + dy)
        lineTo(1.5f, 15.5f + dy)
        close()
    }

    private fun Path.house() {
        moveTo(3.5f, 11.5f); lineTo(12f, 4f); lineTo(20.5f, 11.5f)
        moveTo(6f, 9.5f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 9.5f)
        moveTo(10f, 20f); lineTo(10f, 15f); lineTo(14f, 15f); lineTo(14f, 20f)
    }

    /** A speed dial, its centre at [cy]: an arc over the top and a needle. */
    private fun Path.dial(cy: Float) {
        addArc(RectF(3f, cy - 9f, 21f, cy + 9f), 157f, 226f)
        line(12f, cy, 16.5f, cy - 5.5f)
        addCircle(12f, cy, 1.2f, Path.Direction.CW)
    }
}
