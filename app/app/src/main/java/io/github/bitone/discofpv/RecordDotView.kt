/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.util.AttributeSet

/**
 * A red dot and the recording time at the top middle of the HUD area while
 * the Disco records a video, so the pilot always knows. Used by the modes
 * that do not show it themselves (minimal, fighter), and in the headset.
 * The time is drawn every second; the description stays "REC", so it does
 * not change every second.
 */
class RecordDotView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : HudCanvasView(context, attrs) {

    override fun describe(model: HudModel): String = if (model.recordingSinceMs != null) "REC" else ""

    override fun drawHud(canvas: Canvas) {
        val since = model.recordingSinceMs ?: return
        val s = unit
        val time = HudStyle.recordTime(since, System.currentTimeMillis())
        val size = 32 * s
        val r = 12 * s
        val width = valueWidth(time, "", size) + r * 2 + 10 * s
        val x = w / 2 - width / 2
        val y = 70 * s
        fill.color = RED
        canvas.drawCircle(x + r, y - size * 0.36f, r, fill)
        drawValue(canvas, time, "", x + r * 2 + 10 * s, y, size)
        postInvalidateDelayed(1000)
    }

    private companion object {
        val RED: Int = Color.parseColor("#FF3B30")
    }
}
