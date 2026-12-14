/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet

/**
 * A red dot and "REC" near the top of the HUD area, right of the heading box
 * of the fighter HUD, while the Disco records
 * a video, in every HUD mode and in the headset, so the pilot always knows.
 */
class RecordDotView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : HudCanvasView(context, attrs) {

    override fun describe(model: HudModel): String = if (model.recordingSinceMs != null) "REC" else ""

    override fun drawHud(canvas: Canvas) {
        if (model.recordingSinceMs == null) return
        scalePaints(0.035f)
        val r = text.textSize * 0.4f
        val y = text.textSize * 3f
        val label = "REC"
        val textWidth = text.measureText(label)
        val x = w * 0.58f + r
        fill.color = RED
        canvas.drawCircle(x, y, r, fill)
        text.textAlign = Paint.Align.LEFT
        text.color = RED
        canvas.drawText(label, x + r * 2, y + text.textSize * 0.35f, text)
    }

    private companion object {
        val RED: Int = android.graphics.Color.parseColor("#FF3030")
    }
}
