/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.graphics.RectF
import android.view.Choreographer
import android.view.View
import android.widget.TextView

/**
 * One HUD (hud.xml or hud_headset.xml under [root]): renders [HudModel]
 * in the current [HudMode], switches modes (showing the new mode's name for
 * a moment), shows the moving map in a small square at the bottom right
 * over any mode on demand ([showMap]), the warnings ([HudModel.alerts],
 * last fix) as pills in every mode, and the exposure for a moment after
 * it changes.
 */
class Hud(private val root: View, mode: HudMode) {

    private val classic: ClassicHudView = root.findViewById(R.id.hud_classic)
    private val minimal: MinimalHudView = root.findViewById(R.id.hud_minimal)
    private val fighter: FighterHudView = root.findViewById(R.id.hud_fighter)
    private val map: MapHudView = root.findViewById(R.id.hud_map)
    private val center: CenterIndicatorView = root.findViewById(R.id.hud_center)
    private val rec: RecordDotView = root.findViewById(R.id.hud_rec)
    private val alerts: AlertPillsView = root.findViewById(R.id.hud_alerts)
    private val chip: HudChipView = root.findViewById(R.id.hud_chip)
    private val banner: TextView = root.findViewById(R.id.hud_mode_banner)
    private val hideBanner = Runnable { banner.visibility = View.GONE }
    private var last = HudModel()

    /** Warnings from outside the drone's state, first of all, by key: the
     *  video (VideoWatchdog), refused buttons (HudButton). */
    private val extraAlerts = linkedMapOf<String, String>()

    /** Sets or clears (null) the warning under [key]. */
    fun setAlert(key: String, alert: String?) {
        val changed = if (alert == null) extraAlerts.remove(key) != null else extraAlerts.put(key, alert) != alert
        if (changed) renderAlerts(last)
    }

    fun setVideoAlert(alert: String?) = setAlert("video", alert)

    /** Draws the warnings again: the last fix's age goes on with no telemetry. */
    fun refreshAlerts() = renderAlerts(last)

    var mode: HudMode = mode
        private set

    /** The map square is shown over the current mode (the controller's map button). */
    var mapShown: Boolean = false
        private set

    init {
        show()
    }

    fun setMode(newMode: HudMode, announce: Boolean = true) {
        mode = newMode
        show()
        if (announce) announce("HUD ${newMode.name}")
    }

    fun showMap(shown: Boolean) {
        if (shown == mapShown) return
        mapShown = shown
        show()
    }

    /** Map tiles for the moving map (null: none). */
    fun setTiles(tiles: TileLayer?) {
        map.tiles = tiles
    }

    /** Drawing area of the drawn modes (null: the whole view). */
    fun setArea(area: RectF?) {
        for (v in listOf(classic, minimal, fighter, map, center, rec, alerts, chip)) v.area = area
    }

    /** Size of the drawn HUD against its area (HudCanvasView.hudScale). */
    fun setScale(scale: Float) {
        for (v in listOf(classic, minimal, fighter, map, center, rec, alerts, chip)) v.hudScale = scale
    }

    private fun announce(text: String) {
        banner.text = text
        banner.visibility = View.VISIBLE
        banner.removeCallbacks(hideBanner)
        banner.postDelayed(hideBanner, BANNER_MS)
    }

    private fun show() {
        classic.visibility = if (mode == HudMode.CLASSIC) View.VISIBLE else View.GONE
        minimal.visibility = if (mode == HudMode.MINIMAL) View.VISIBLE else View.GONE
        fighter.visibility = if (mode == HudMode.FIGHTER) View.VISIBLE else View.GONE
        rec.visibility = if (mode == HudMode.CLASSIC) View.GONE else View.VISIBLE
        map.visibility = if (mapShown) View.VISIBLE else View.GONE
        minimal.mapShown = mapShown
        alerts.topFraction = if (mode == HudMode.FIGHTER) FIGHTER_ALERTS_TOP else ALERTS_TOP
    }

    private var pending: HudModel? = null
    private val frame = Choreographer.FrameCallback {
        pending?.let { m ->
            pending = null
            render(m)
        }
    }

    /**
     * The latest model, drawn on the next display frame: telemetry comes as
     * many small updates (attitude, speeds, position... each its own
     * message), drawing each one would queue frames and delay them all.
     */
    fun submit(m: HudModel) {
        if (pending == null) Choreographer.getInstance().postFrameCallback(frame)
        pending = m
    }

    fun render(m: HudModel) {
        if (m.photosTaken > last.photosTaken) announce("PHOTO")
        val ev = m.exposure
        if (ev != null && last.exposure != null && ev != last.exposure) chip.show(HudIcon.EXPOSURE, HudStyle.evText(ev))
        last = m
        classic.model = m
        minimal.model = m
        fighter.model = m
        map.model = m
        center.model = m
        rec.model = m
        renderAlerts(m)
    }

    private fun renderAlerts(m: HudModel) {
        val lines = ((if (m.connected) extraAlerts.values.toList() else emptyList()) + m.alerts).toMutableList()
        val fix = m.lastFix
        if (m.position == null && fix != null) {
            lines += HudAlerts.lastFix(fix, System.currentTimeMillis())
        }
        alerts.lines = lines
    }

    private companion object {
        const val BANNER_MS = 2000L
        const val ALERTS_TOP = 0.2f
        const val FIGHTER_ALERTS_TOP = 0.62f
    }
}
