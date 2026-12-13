/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.parrot.drone.groundsdk.GroundSdk
import com.parrot.drone.groundsdk.ManagedGroundSdk
import com.parrot.drone.groundsdk.Ref
import com.parrot.drone.groundsdk.device.DeviceState
import com.parrot.drone.groundsdk.device.Drone
import com.parrot.drone.groundsdk.device.RemoteControl
import com.parrot.drone.groundsdk.device.instrument.FlyingIndicators
import com.parrot.drone.groundsdk.device.peripheral.MagnetometerWith1StepCalibration
import com.parrot.drone.groundsdk.device.peripheral.MagnetometerWith3StepCalibration
import com.parrot.drone.groundsdk.device.peripheral.Pitot
import com.parrot.drone.groundsdk.device.pilotingitf.ManualFlightPilotingItf

/**
 * The calibrations FreeFlight Pro did, on the ground: the Disco's airspeed
 * sensor (pitot), its compass (turned around its three axes), its level
 * (flat trim, the accelerometers) and the SkyController 2's compass. Each
 * section shows what the device reports and starts its procedure. The
 * Disco's steps follow FreeFlight's order: pitot first, then the compass.
 */
class CalibrationActivity : Activity() {

    private lateinit var groundSdk: GroundSdk
    private val refs = mutableListOf<Ref<*>>()
    private var rcRefs = mutableListOf<Ref<*>>()
    private var rcUid: String? = null

    private var pitot: Pitot? = null
    private var pitotStarted = false
    private var compass: MagnetometerWith3StepCalibration? = null
    private var piloting: ManualFlightPilotingItf? = null
    private var rcCompass: MagnetometerWith1StepCalibration? = null
    private var landed = false
    private var connected = true

    private lateinit var groundNote: TextView
    private lateinit var pitotState: TextView
    private lateinit var pitotButton: Button
    private lateinit var compassState: TextView
    private lateinit var compassButton: Button
    private lateinit var trimState: TextView
    private lateinit var trimButton: Button
    private lateinit var rcState: TextView
    private lateinit var rcButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(24), px(24), px(24))
        }
        fun place(v: View, top: Int) {
            column.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(top) })
        }
        fun text(style: Int, value: String, top: Int = 0) =
            TextView(this, null, 0, style).apply { text = value; place(this, top) }
        fun row(onClick: () -> Unit) = Button(this, null, 0, R.style.SettingRow).apply {
            setOnClickListener { onClick() }
            place(this, 6)
        }

        text(R.style.Title, getString(R.string.cal_title))
        text(R.style.SettingNote, getString(R.string.cal_intro), 6)
        groundNote = TextView(this, null, 0, R.style.Card).apply { visibility = View.GONE; place(this, 16) }

        text(R.style.Section, getString(R.string.cal_pitot_section), 24)
        pitotState = text(R.style.SettingNote, "")
        pitotButton = row { pitot?.let { pitotStarted = true; it.startCalibrationProcess(); render() } }
        text(R.style.SettingNote, getString(R.string.cal_pitot_how), 6)

        text(R.style.Section, getString(R.string.cal_compass_section), 24)
        compassState = text(R.style.SettingNote, "")
        compassButton = row {
            compass?.let { if (it.calibrationProcessState == null) it.startCalibrationProcess() else it.cancelCalibrationProcess() }
        }
        text(R.style.SettingNote, getString(R.string.cal_compass_how), 6)

        text(R.style.Section, getString(R.string.cal_trim_section), 24)
        trimState = text(R.style.SettingNote, "")
        trimButton = row { piloting?.flatTrim() }
        text(R.style.SettingNote, getString(R.string.cal_trim_how), 6)

        text(R.style.Section, getString(R.string.cal_rc_section), 24)
        rcState = text(R.style.SettingNote, "")
        rcButton = row {
            rcCompass?.let { if (it.calibrationProcessState == null) it.startCalibrationProcess() else it.cancelCalibrationProcess() }
        }
        text(R.style.SettingNote, getString(R.string.cal_rc_how), 6)

        text(R.style.SettingNote, getString(R.string.cal_gyro_note), 24)

        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })

        groundSdk = ManagedGroundSdk.obtainSession(this)
        val drone = intent.getStringExtra(DroneScreenActivity.EXTRA_DRONE_UID)?.let { groundSdk.getDrone(it) { finish() } }
        if (drone == null) {
            finish()
            return
        }
        watch(drone)
        refs += groundSdk.getRemoteControlList({ it.state.connectionState == DeviceState.ConnectionState.CONNECTED }) {
            watchRc(it?.firstOrNull()?.uid?.let { uid -> groundSdk.getRemoteControl(uid) })
        }
        render()
    }

    private fun watch(drone: Drone) {
        refs += drone.getState { connected = it?.connectionState == DeviceState.ConnectionState.CONNECTED; render() }
        refs += drone.getPeripheral(Pitot::class.java) { pitot = it; render() }
        refs += drone.getPeripheral(MagnetometerWith3StepCalibration::class.java) { compass = it; render() }
        refs += drone.getPilotingItf(ManualFlightPilotingItf::class.java) { piloting = it; render() }
        refs += drone.getInstrument(FlyingIndicators::class.java) {
            landed = it?.state == FlyingIndicators.State.LANDED
            render()
        }
    }

    /** Follows the connected controller's compass, [rc] null when none. */
    private fun watchRc(rc: RemoteControl?) {
        if (rc?.uid == rcUid) return
        rcRefs.forEach { it.close() }
        rcRefs = mutableListOf()
        rcUid = rc?.uid
        rcCompass = null
        rc?.let { rcRefs += it.getPeripheral(MagnetometerWith1StepCalibration::class.java) { m -> rcCompass = m; render() } }
        render()
    }

    override fun onDestroy() {
        rcCompass?.takeIf { it.calibrationProcessState != null }?.cancelCalibrationProcess()
        compass?.takeIf { it.calibrationProcessState != null }?.cancelCalibrationProcess()
        rcRefs.forEach { it.close() }
        refs.forEach { it.close() }
        super.onDestroy()
    }

    private fun render() {
        val ground = connected && landed
        groundNote.visibility = if (ground) View.GONE else View.VISIBLE
        groundNote.text = getString(if (!connected) R.string.cal_waiting else R.string.cal_landed_only)

        val p = pitot
        if (p?.isCalibrated == true) pitotStarted = false
        pitotState.text = getString(when {
            p == null -> R.string.cal_unavailable
            p.isCalibrated -> R.string.cal_done
            pitotStarted -> R.string.cal_pitot_running
            else -> R.string.cal_required
        })
        pitotButton.text = getString(R.string.cal_pitot_start)
        pitotButton.isEnabled = p != null && ground

        val c = compass
        val process = c?.calibrationProcessState
        compassState.text = when {
            c == null -> getString(R.string.cal_unavailable)
            process != null -> CalibrationSteps.compassStep(process.currentAxis.name,
                process.calibratedAxes.map { it.name }.toSet(), process.failed()).let { getString(stepText(it)) }
            c.isCalibrated -> getString(R.string.cal_done)
            else -> getString(R.string.cal_required)
        }
        compassButton.text = getString(if (process == null) R.string.cal_compass_start else R.string.cal_cancel)
        compassButton.isEnabled = c != null && (ground || process != null)

        val f = piloting
        trimState.text = getString(when {
            f == null -> R.string.cal_unavailable
            f.isFlatTrimmed -> R.string.cal_trim_done
            else -> R.string.cal_trim_not_done
        })
        trimButton.text = getString(R.string.cal_trim_start)
        trimButton.isEnabled = f != null && ground

        val r = rcCompass
        val rp = r?.calibrationProcessState
        rcState.text = when {
            r == null && rcUid == null -> getString(R.string.cal_rc_none)
            r == null -> getString(R.string.cal_rc_unavailable)
            rp != null -> getString(R.string.cal_rc_progress, rp.rollProgress(), rp.pitchProgress(), rp.yawProgress())
            r.isCalibrated -> getString(R.string.cal_done)
            else -> getString(R.string.cal_required)
        }
        rcButton.text = getString(if (rp == null) R.string.cal_rc_start else R.string.cal_cancel)
        rcButton.isEnabled = r != null
    }

    private fun stepText(step: CalibrationSteps.Step): Int = when (step) {
        CalibrationSteps.Step.ROLL -> R.string.cal_compass_roll
        CalibrationSteps.Step.PITCH -> R.string.cal_compass_pitch
        CalibrationSteps.Step.YAW -> R.string.cal_compass_yaw
        CalibrationSteps.Step.FAILED -> R.string.cal_failed
        CalibrationSteps.Step.DONE -> R.string.cal_done
        CalibrationSteps.Step.WAIT -> R.string.cal_compass_wait
    }
}
