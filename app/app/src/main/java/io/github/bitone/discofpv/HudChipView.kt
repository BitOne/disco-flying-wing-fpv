/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet

/**
 * A short notice in a dark pill near the bottom middle of the HUD area,
 * shown for [SHOW_MS] after [show]: the exposure after a turn of the
 * controller's right wheel. Its description is the notice while shown.
 */
class HudChipView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : HudCanvasView(context, attrs) {

    private var icon: HudIcon? = null
    private var label: String = ""
    private val hide = Runnable {
        label = ""
        contentDescription = ""
        visibility = GONE
    }

    /** Shows [label] with [icon] for a moment. */
    fun show(icon: HudIcon?, label: String) {
        this.icon = icon
        this.label = label
        contentDescription = label
        visibility = VISIBLE
        invalidate()
        removeCallbacks(hide)
        postDelayed(hide, SHOW_MS)
    }

    override fun describe(model: HudModel): String = label

    override fun drawHud(canvas: Canvas) {
        if (label.isEmpty()) return
        val s = unit
        drawPill(canvas, icon, label, w / 2, h * 0.78f, 62 * s, CHIP_COLOR, HUD_COLOR, centred = true)
    }

    private companion object {
        const val SHOW_MS = 2000L
    }
}
