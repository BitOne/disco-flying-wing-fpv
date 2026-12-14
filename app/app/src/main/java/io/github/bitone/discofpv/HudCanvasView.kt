/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * Base for the drawn HUD modes: holds the [HudModel], shared paints sized
 * from the view (so the same view works full screen and in the headset
 * overlay), an accessibility description of what is shown (also what the
 * end-to-end tests read), and the pieces the modes share: icons, values
 * with their unit, the battery gauge, signal bars, the aircraft mark and
 * the horizon, pills.
 */
abstract class HudCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var model: HudModel = HudModel()
        set(value) {
            field = value
            val description = describe(value)
            if (description != contentDescription) contentDescription = description
            invalidate()
        }

    /** What the view shows, as text. */
    protected abstract fun describe(model: HudModel): String

    /**
     * The part of the view the HUD draws in (pixels): all of it full
     * screen; in the headset, the middle of the video, the part seen
     * through the lenses (HudArea).
     */
    var area: RectF? = null
        set(value) {
            field = value
            invalidate()
        }

    /** The map square is shown at the bottom right (MapHudView): keep clear of it. */
    var mapShown: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    /**
     * Size of the HUD's text and icons against the area's height: 1 on the
     * phone's screen, more in the headset, where the area is small and seen
     * through lenses.
     */
    var hudScale: Float = 1f
        set(value) {
            field = value
            invalidate()
        }

    private val drawArea = RectF()

    /** One unit of the HUD's layout, in pixels: 1/1080 of the area's height, times [hudScale]. */
    protected val unit: Float get() = h / 1080f * hudScale

    /** Width and height of the drawing area. */
    protected val w: Float get() = drawArea.width()
    protected val h: Float get() = drawArea.height()

    /** Draws the HUD in a [w] x [h] area at the origin. */
    protected abstract fun drawHud(canvas: Canvas)

    final override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawArea.set(area ?: RectF(0f, 0f, width.toFloat(), height.toFloat()))
        if (drawArea.isEmpty) return
        canvas.save()
        canvas.translate(drawArea.left, drawArea.top)
        drawHud(canvas)
        canvas.restore()
    }

    protected val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = HUD_COLOR
        setShadowLayer(3f, 1f, 1f, SHADOW_COLOR)
    }

    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = HUD_COLOR
        setShadowLayer(3f, 1f, 1f, SHADOW_COLOR)
    }

    protected val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = HUD_COLOR
        typeface = MEDIUM
        fontFeatureSettings = "'tnum'"
        setShadowLayer(3f, 1f, 1f, SHADOW_COLOR)
    }

    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        setShadowLayer(3f, 1f, 1f, SHADOW_COLOR)
    }

    private val plain = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    /** Sets paint sizes from the area height (call at the start of drawHud). */
    protected fun scalePaints(textFraction: Float) {
        text.textSize = maxOf(MIN_TEXT_PX, h * textFraction * hudScale)
        line.strokeWidth = maxOf(2f, h / 300f)
    }

    protected fun colorFor(warning: Boolean) = if (warning) WARNING_COLOR else HUD_COLOR

    /** Draws [kind] centred on ([cx], [cy]), [size] pixels wide. */
    protected fun drawIcon(canvas: Canvas, kind: HudIcon, cx: Float, cy: Float, size: Float, color: Int = HUD_COLOR) {
        icon.color = color
        HudIcons.draw(canvas, kind, cx, cy, size, icon)
    }

    /** Width of a value and its unit (a smaller, lighter word after it) at text size [size]. */
    protected fun valueWidth(value: String, unit: String, size: Float): Float {
        text.textSize = size
        text.typeface = BOLD
        val v = text.measureText(value)
        if (unit.isEmpty()) return v
        text.textSize = size * UNIT_SCALE
        text.typeface = REGULAR
        return v + size * 0.12f + text.measureText(unit)
    }

    /**
     * Draws a value and its unit with the baseline at [y]: from [x] when
     * [align] is LEFT, ending at [x] when RIGHT, centred on it when CENTER.
     * Returns the width.
     */
    protected fun drawValue(
        canvas: Canvas, value: String, unit: String, x: Float, y: Float, size: Float,
        align: Paint.Align = Paint.Align.LEFT, color: Int = HUD_COLOR,
    ): Float {
        val width = valueWidth(value, unit, size)
        var left = when (align) {
            Paint.Align.LEFT -> x
            Paint.Align.RIGHT -> x - width
            Paint.Align.CENTER -> x - width / 2
        }
        text.textAlign = Paint.Align.LEFT
        text.color = color
        text.textSize = size
        text.typeface = BOLD
        canvas.drawText(value, left, y, text)
        if (unit.isNotEmpty()) {
            left += text.measureText(value) + size * 0.12f
            text.textSize = size * UNIT_SCALE
            text.typeface = REGULAR
            text.alpha = 210
            canvas.drawText(unit, left, y, text)
            text.alpha = 255
        }
        text.textSize = size
        text.typeface = MEDIUM
        return width
    }

    /** Draws plain text in the medium weight; returns its width. */
    protected fun drawLabel(
        canvas: Canvas, label: String, x: Float, y: Float, size: Float,
        align: Paint.Align = Paint.Align.LEFT, color: Int = HUD_COLOR,
    ): Float {
        text.textSize = size
        text.typeface = MEDIUM
        text.textAlign = align
        text.color = color
        canvas.drawText(label, x, y, text)
        return text.measureText(label)
    }

    /**
     * The Disco's battery as a gauge [bw] x [bh] at ([x], [y]): filled to
     * [percent], what the way home needs ([homePercent]) marked by a white
     * tick, the part below it amber while there is spare above it.
     */
    protected fun drawBattery(canvas: Canvas, x: Float, y: Float, bw: Float, bh: Float, percent: Int?, homePercent: Int?) {
        val level = HudStyle.batteryLevel(percent, homePercent)
        val stroke = maxOf(2f, bh / 14f)
        val pad = stroke * 1.3f
        val r = bh / 3.2f
        rect.set(x, y, x + bw, y + bh)
        plain.style = Paint.Style.FILL
        plain.color = Color.argb(70, 0, 0, 0)
        canvas.drawRoundRect(rect, r, r, plain)
        line.color = HUD_COLOR
        val width = line.strokeWidth
        line.strokeWidth = stroke
        canvas.drawRoundRect(rect, r, r, line)
        line.strokeWidth = width
        fill.color = HUD_COLOR
        rect.set(x + bw + stroke * 0.6f, y + bh * 0.3f, x + bw + stroke * 2.4f, y + bh * 0.7f)
        canvas.drawRoundRect(rect, stroke, stroke, fill)
        val inner = bw - 2 * pad
        val pct = (percent ?: 0).coerceIn(0, 100)
        if (percent != null && pct > 0) {
            plain.color = when (level) {
                HudLevel.FINE -> OK_COLOR
                HudLevel.WATCH -> WATCH_COLOR
                HudLevel.ACT -> ACT_COLOR
            }
            rect.set(x + pad, y + pad, x + pad + inner * pct / 100f, y + bh - pad)
            canvas.drawRoundRect(rect, r * 0.6f, r * 0.6f, plain)
        }
        val home = homePercent?.coerceIn(0, 100) ?: return
        if (level == HudLevel.FINE && pct > home) {
            plain.color = WATCH_COLOR
            rect.set(x + pad, y + pad, x + pad + inner * home / 100f, y + bh - pad)
            canvas.drawRoundRect(rect, r * 0.6f, r * 0.6f, plain)
        }
        val tx = x + pad + inner * home / 100f
        rect.set(tx - stroke * 0.6f, y - bh * 0.18f, tx + stroke * 0.6f, y + bh * 1.18f)
        fill.color = HUD_COLOR
        canvas.drawRect(rect, fill)
    }

    /** Four signal bars, [size] tall, the first [bars] lit in [color]. Returns the width. */
    protected fun drawBars(canvas: Canvas, x: Float, y: Float, size: Float, bars: Int, color: Int = HUD_COLOR): Float {
        val bw = size / 6.5f
        val gap = size / 13f
        for (i in 0 until 4) {
            val bh = size * (0.3f + 0.233f * i)
            fill.color = if (i < bars) color else DIM_COLOR
            rect.set(x + i * (bw + gap), y + size - bh, x + i * (bw + gap) + bw, y + size)
            canvas.drawRoundRect(rect, bw / 3, bw / 3, fill)
        }
        fill.color = HUD_COLOR
        return 4 * bw + 3 * gap
    }

    /** The aircraft mark at the centre of the area: wings and a W, [size] wide. */
    protected fun drawAircraft(canvas: Canvas, size: Float) {
        val cx = w / 2
        val cy = h / 2
        val u = size / 3.8f
        line.color = HUD_COLOR
        canvas.drawLine(cx - 1.9f * u, cy, cx - 0.8f * u, cy, line)
        canvas.drawLine(cx + 0.8f * u, cy, cx + 1.9f * u, cy, line)
        canvas.drawLine(cx - 0.8f * u, cy, cx - 0.4f * u, cy + 0.35f * u, line)
        canvas.drawLine(cx - 0.4f * u, cy + 0.35f * u, cx, cy, line)
        canvas.drawLine(cx, cy, cx + 0.4f * u, cy + 0.35f * u, line)
        canvas.drawLine(cx + 0.4f * u, cy + 0.35f * u, cx + 0.8f * u, cy, line)
    }

    /**
     * A light dashed horizon as the camera sees it (attitude plus camera
     * tilt), open in the middle, [halfLength] each side of the centre.
     */
    protected fun drawHorizon(canvas: Canvas, m: HudModel, halfLength: Float) {
        val roll = m.viewRoll ?: return
        val pitch = m.viewPitch ?: 0.0
        val cx = w / 2
        val cy = h / 2
        canvas.save()
        canvas.rotate(-roll.toFloat(), cx, cy)
        canvas.translate(0f, (pitch * h / 50.0).toFloat())
        line.color = HUD_COLOR
        line.alpha = 140
        val dash = h / 40f
        var x = halfLength * 0.3f
        while (x < halfLength) {
            val end = minOf(x + dash, halfLength)
            canvas.drawLine(cx + x, cy, cx + end, cy, line)
            canvas.drawLine(cx - x, cy, cx - end, cy, line)
            x += dash * 1.6f
        }
        line.alpha = 255
        canvas.restore()
    }

    /**
     * A pill: rounded background in [background], an icon and a label in
     * [foreground], [height] tall, from [left], or centred on it when
     * [centred]. Returns its width.
     */
    protected fun drawPill(
        canvas: Canvas, kind: HudIcon?, label: String, left: Float, top: Float, height: Float,
        background: Int, foreground: Int, centred: Boolean = false,
    ): Float {
        val size = height * 0.5f
        text.textSize = size
        text.typeface = MEDIUM
        val iconSize = height * 0.66f
        val pad = height * 0.42f
        val labelWidth = text.measureText(label)
        val width = pad + (if (kind != null) iconSize + height * 0.2f else 0f) + labelWidth + pad
        val x = if (centred) left - width / 2 else left
        rect.set(x, top, x + width, top + height)
        plain.style = Paint.Style.FILL
        plain.color = background
        canvas.drawRoundRect(rect, height / 2, height / 2, plain)
        var cursor = x + pad
        if (kind != null) {
            icon.color = foreground
            icon.clearShadowLayer()
            HudIcons.draw(canvas, kind, cursor + iconSize / 2, top + height / 2, iconSize, icon)
            icon.setShadowLayer(3f, 1f, 1f, SHADOW_COLOR)
            cursor += iconSize + height * 0.2f
        }
        plain.color = foreground
        plain.textSize = size
        plain.typeface = MEDIUM
        plain.textAlign = Paint.Align.LEFT
        canvas.drawText(label, cursor, top + height / 2 + size * 0.36f, plain)
        return width
    }

    /** Colour of a value at [level]: white, amber or red. */
    protected fun levelColor(level: HudLevel): Int = when (level) {
        HudLevel.FINE -> HUD_COLOR
        HudLevel.WATCH -> WATCH_COLOR
        HudLevel.ACT -> ACT_COLOR
    }

    companion object {
        /** Smallest readable text, pixels. */
        const val MIN_TEXT_PX = 12f

        const val UNIT_SCALE = 0.55f

        val HUD_COLOR: Int = Color.WHITE
        val OK_COLOR: Int = Color.parseColor("#5BE38A")
        val WATCH_COLOR: Int = Color.parseColor("#FFB020")
        val ACT_COLOR: Int = Color.parseColor("#FF4D4D")
        val WARNING_COLOR: Int = ACT_COLOR
        val DIM_COLOR: Int = Color.argb(90, 255, 255, 255)
        val SHADOW_COLOR: Int = Color.parseColor("#E0000000")
        val CHIP_COLOR: Int = Color.argb(115, 0, 0, 0)

        val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
}
