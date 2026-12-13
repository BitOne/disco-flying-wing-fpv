/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 * Portions copyright (c) 2019-Present PARROT DRONES SAS. All rights reserved.
 */
package io.github.bitone.discofpv

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.TextView
import com.parrot.drone.groundsdk.device.Drone
import com.parrot.drone.groundsdk.hmd.GsdkHmdView

/**
 * Side-by-side headset (FPV) view: the live stream rendered once per eye
 * with lens distortion correction (GroundSdk's GsdkHmdView), and the HUD as
 * the HMD overlay, so it appears in both eyes. The headset HUD
 * (hud_headset.xml) stays in the middle of the video, the part seen through
 * the lenses (its size is a setting).
 *
 * Head tracking (a setting, on by default): the phone's orientation points
 * the Disco's camera in its fisheye picture; the HUD shows where the
 * centred view is, and the recentre button brings it back in front of the
 * eyes (HeadTracker).
 *
 * A tap shows the lens calibration panel (left and right lens offsets,
 * height, video zoom), applied live and saved for the next sessions.
 */
class HeadsetActivity : DroneScreenActivity() {

    private var hmdView: GsdkHmdView? = null
    private var tracker: HeadTracker? = null
    private var lens = LensSettings()
    private val stats = RenderStats()
    private val counters = LongArray(4)
    private val main = Handler(Looper.getMainLooper())
    private val statsTick = object : Runnable {
        override fun run() {
            val view = hmdView ?: return
            view.getRenderStats(counters)
            stats.line(SystemClock.elapsedRealtime(), view.frameCount, counters)?.let { Log.i(TAG, it) }
            main.postDelayed(this, STATS_EVERY_MS)
        }
    }

    override fun onDroneReady(drone: Drone) {
        setContentView(R.layout.activity_headset)
        preferFastestDisplay()
        val view: GsdkHmdView = findViewById(R.id.hmd)
        hmdView = view
        val hudView = layoutInflater.inflate(R.layout.hud_headset, null)
        HeadsetHudSizer.attach(hudView, { hud }, settings.headsetHudPercent)
        view.setOverlay(hudView)
        withLiveStream { view.setStream(it) }
        setupHud(hudView)
        if (settings.headTracking) tracker = HeadTracker(this, drone).takeIf { it.available }
        lens = LensSettings.load(this)
        applyLens()
        bindLensPanel(view)
    }

    /**
     * Asks for the display's fastest refresh rate at its current resolution,
     * so a new video frame waits less for the next refresh.
     */
    @Suppress("DEPRECATION")
    private fun preferFastestDisplay() {
        val display = windowManager.defaultDisplay ?: return
        val current = display.mode
        val fastest = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = fastest.modeId }
        Log.i(TAG, "display: ${fastest.refreshRate} Hz (was ${current.refreshRate} Hz)")
    }

    private fun applyLens() {
        hmdView?.apply {
            setLeftLensOffset(lens.left)
            setRightLensOffset(lens.right)
            setLensesVerticalOffset(lens.vertical)
            setVideoZoom(lens.zoom)
        }
        findViewById<TextView>(R.id.lens_left).text = lens.leftText()
        findViewById<TextView>(R.id.lens_right).text = lens.rightText()
        findViewById<TextView>(R.id.lens_vertical).text = lens.verticalText()
        findViewById<TextView>(R.id.lens_zoom).text = lens.zoomText()
    }

    private fun bindLensPanel(hmd: View) {
        val panel = findViewById<View>(R.id.lens_panel)
        hmd.setOnClickListener {
            panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        findViewById<View>(R.id.lens_done).setOnClickListener { panel.visibility = View.GONE }
        fun step(id: Int, change: (LensSettings) -> LensSettings) {
            findViewById<View>(id).setOnClickListener {
                lens = change(lens)
                LensSettings.save(this, lens)
                applyLens()
            }
        }
        step(R.id.lens_left_minus) { it.stepLeft(-1) }
        step(R.id.lens_left_plus) { it.stepLeft(1) }
        step(R.id.lens_right_minus) { it.stepRight(-1) }
        step(R.id.lens_right_plus) { it.stepRight(1) }
        step(R.id.lens_vertical_minus) { it.stepVertical(-1) }
        step(R.id.lens_vertical_plus) { it.stepVertical(1) }
        step(R.id.lens_zoom_minus) { it.stepZoom(-1) }
        step(R.id.lens_zoom_plus) { it.stepZoom(1) }
    }

    override fun onResume() {
        super.onResume()
        tracker?.start()
        main.post(statsTick)
    }

    override fun onPause() {
        main.removeCallbacks(statsTick)
        tracker?.stop()
        super.onPause()
    }

    /** Head tracking: the current head pose becomes the centred view. */
    override fun recenterView() {
        tracker?.recenter() ?: super.recenterView()
    }

    override fun videoFrameCount(): Int = hmdView?.frameCount ?: -1

    override fun onDestroy() {
        hmdView?.setStream(null)
        super.onDestroy()
    }

    private companion object {
        const val TAG = "Headset"
        const val STATS_EVERY_MS = 5000L
    }
}
