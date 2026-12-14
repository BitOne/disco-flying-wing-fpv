/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.util.AttributeSet

/**
 * The HUD's warnings, one pill each, stacked from [topFraction] of the
 * area down: an icon and the warning, red to act now, amber to watch, dark
 * for a plain notice (HudStyle). At most [MAX_PILLS]; the rest are counted
 * in a last pill. The description lists them all, one per line.
 */
class AlertPillsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : HudCanvasView(context, attrs) {

    /** The warnings, most severe first. */
    var lines: List<String> = emptyList()
        set(value) {
            if (value == field) return
            field = value
            contentDescription = value.joinToString("\n")
            visibility = if (value.isEmpty()) GONE else VISIBLE
            invalidate()
        }

    /** Where the first pill's top is, as a fraction of the area's height. */
    var topFraction: Float = 0.2f
        set(value) {
            field = value
            invalidate()
        }

    override fun describe(model: HudModel): String = lines.joinToString("\n")

    override fun drawHud(canvas: Canvas) {
        if (lines.isEmpty()) return
        val s = unit
        val height = 58 * s
        var top = h * topFraction
        val shown = if (lines.size > MAX_PILLS) lines.take(MAX_PILLS - 1) else lines
        for (line in shown) {
            val level = HudStyle.alertLevel(line)
            val (background, foreground) = when (level) {
                HudLevel.ACT -> ACT_COLOR to Color.WHITE
                HudLevel.WATCH -> WATCH_COLOR to DARK
                HudLevel.FINE -> CHIP_COLOR to Color.WHITE
            }
            drawPill(canvas, HudStyle.alertIcon(line), line, w / 2, top, height, background, foreground, centred = true)
            top += height + 12 * s
        }
        if (shown.size < lines.size) {
            drawPill(canvas, null, "+${lines.size - shown.size}", w / 2, top, height, CHIP_COLOR, Color.WHITE,
                centred = true)
        }
    }

    private companion object {
        const val MAX_PILLS = 4
        val DARK: Int = Color.parseColor("#141414")
    }
}
