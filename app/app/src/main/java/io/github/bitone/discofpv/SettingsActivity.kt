/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import com.parrot.drone.groundsdk.device.DeviceState
import com.parrot.drone.groundsdk.device.instrument.BatteryInfo
import com.parrot.drone.groundsdk.device.peripheral.SystemInfo
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView

/**
 * Settings ([AppSettings]): each row shows its value, a tap moves to the
 * next one. The map's background and offline download have their own
 * screen ([MapActivity]). Applied the next time a drone screen opens.
 */
class SettingsActivity : Activity() {

    private var settings = AppSettings()
    private lateinit var groundSdk: com.parrot.drone.groundsdk.GroundSdk
    private val rcRefs = mutableListOf<com.parrot.drone.groundsdk.Ref<*>>()
    private var rcUid: String? = null
    private var rcFirmware: String? = null
    private var rcHardware: String? = null
    private var rcBattery: Int? = null
    private var rcCharging: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        row(R.id.setting_map_button) { it.copy(mapButton = it.mapButton.next()) }
        row(R.id.setting_map_hold) { it.copy(mapHold = !it.mapHold) }
        row(R.id.setting_last_fix) { it.copy(rememberLastFix = !it.rememberLastFix) }
        row(R.id.setting_hud_size) { it.nextHudPercent() }
        row(R.id.setting_head_tracking) { it.copy(headTracking = !it.headTracking) }
        row(R.id.setting_recenter_button) { it.copy(recenterButton = it.recenterButton.next()) }
        row(R.id.setting_way_home_warnings) { it.copy(wayHomeWarnings = !it.wayHomeWarnings) }
        row(R.id.setting_way_home_alarm) { it.copy(wayHomeAlarm = !it.wayHomeAlarm) }
        findViewById<Button>(R.id.setting_map).setOnClickListener {
            startActivity(Intent(this, MapActivity::class.java))
        }
        findViewById<Button>(R.id.setting_forget_fix).setOnClickListener {
            LastFixStore(this).clear()
            findViewById<TextView>(R.id.setting_last_fix_value).text = getString(R.string.last_fix_none)
        }
        for ((id, kind) in LOG_BOXES) {
            findViewById<android.widget.CheckBox>(id).setOnClickListener { box ->
                val on = (box as android.widget.CheckBox).isChecked
                settings = settings.copy(logKinds = if (on) settings.logKinds + kind else settings.logKinds - kind)
                AppSettings.save(this, settings)
                CommandLog.apply(this, settings.logKinds)
                refresh()
            }
        }
        findViewById<Button>(R.id.setting_save_log).setOnClickListener {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, "disco-fpv-log-" +
                    java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date()) + ".txt")
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                        android.net.Uri.parse("content://com.android.providers.downloads.documents/root/downloads"))
                }
            }, SAVE_LOG)
        }
        findViewById<Button>(R.id.setting_clear_log).setOnClickListener {
            CommandLog.clear(this)
            refresh()
        }
        findViewById<Button>(R.id.setting_controller_drones).setOnClickListener {
            startActivity(Intent(this, ControllerDronesActivity::class.java))
        }
        groundSdk = com.parrot.drone.groundsdk.ManagedGroundSdk.obtainSession(this)
        groundSdk.getRemoteControlList({ it.state.connectionState == DeviceState.ConnectionState.CONNECTED }) { list ->
            followController(list?.firstOrNull()?.uid)
        }
        showController()
        findViewById<Button>(R.id.setting_forget_wifi).setOnClickListener {
            TrustedDrones(this).clear()
            showTrusted()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != SAVE_LOG || resultCode != RESULT_OK || uri == null) return
        val ok = runCatching {
            contentResolver.openOutputStream(uri, "wt")!!.use { CommandLog.copyTo(this, it) }
        }.getOrDefault(false)
        android.widget.Toast.makeText(this, if (ok) R.string.log_saved else R.string.log_save_failed,
            android.widget.Toast.LENGTH_LONG).show()
    }

    /** Watches the connected controller's firmware and battery, or clears them when none is connected. */
    private fun followController(uid: String?) {
        if (uid == rcUid) return
        rcRefs.forEach { it.close() }
        rcRefs.clear()
        rcUid = uid
        rcFirmware = null
        rcHardware = null
        rcBattery = null
        rcCharging = null
        val rc = uid?.let { groundSdk.getRemoteControl(it) }
        if (rc != null) {
            rcRefs += rc.getPeripheral(SystemInfo::class.java) {
                rcFirmware = it?.firmwareVersion?.takeIf { v -> v.isNotEmpty() }
                rcHardware = it?.hardwareVersion?.takeIf { v -> v.isNotEmpty() }
                showController()
            }
            rcRefs += rc.getInstrument(BatteryInfo::class.java) {
                rcBattery = it?.batteryLevel
                rcCharging = it?.isCharging
                showController()
            }
        }
        showController()
    }

    /** The connected controller's firmware, hardware and battery, as the controller reports them. */
    private fun showController() {
        val unknown = getString(R.string.controller_info_unknown)
        findViewById<TextView>(R.id.setting_controller_info).text = if (rcUid == null) {
            getString(R.string.controller_info_none)
        } else {
            getString(R.string.controller_info, rcFirmware ?: unknown, rcHardware ?: unknown,
                rcBattery?.let { "$it %" } ?: unknown,
                when (rcCharging) {
                    true -> getString(R.string.controller_info_charging)
                    false -> getString(R.string.controller_info_discharging)
                    null -> unknown
                })
        }
    }

    override fun onDestroy() {
        rcRefs.forEach { it.close() }
        rcRefs.clear()
        super.onDestroy()
    }

    /** How many Discos connect by themselves over Wi-Fi ([ConnectionGuard]). */
    private fun showTrusted() {
        findViewById<Button>(R.id.setting_forget_wifi).apply {
            val n = TrustedDrones(this@SettingsActivity).all().size
            text = getString(R.string.forget_wifi_discos, n)
            isEnabled = n > 0
        }
    }

    override fun onResume() {
        super.onResume()
        showTrusted()
        // back from the map screen: its choice shows here
        settings = AppSettings.load(this)
        refresh()
    }

    private companion object {
        const val SAVE_LOG = 1
        val LOG_BOXES = listOf(
            R.id.setting_log_commands to LogKind.COMMANDS,
            R.id.setting_log_frame_rate to LogKind.FRAME_RATE,
            R.id.setting_log_app to LogKind.APP,
            R.id.setting_log_system to LogKind.SYSTEM,
        )
    }

    private fun row(id: Int, change: (AppSettings) -> AppSettings) {
        findViewById<Button>(id).setOnClickListener {
            settings = change(settings)
            AppSettings.save(this, settings)
            refresh()
        }
    }

    private fun refresh() {
        val s = settings
        findViewById<Button>(R.id.setting_map_button).text = getString(R.string.setting_map_button, s.mapButton.label)
        findViewById<Button>(R.id.setting_map_hold).text =
            getString(R.string.setting_map_hold, getString(if (s.mapHold) R.string.map_hold else R.string.map_toggle))
        findViewById<Button>(R.id.setting_last_fix).text =
            getString(R.string.setting_last_fix, getString(if (s.rememberLastFix) R.string.on else R.string.off))
        findViewById<Button>(R.id.setting_hud_size).text = getString(R.string.setting_hud_size, s.headsetHudPercent)
        findViewById<Button>(R.id.setting_head_tracking).text =
            getString(R.string.setting_head_tracking, getString(if (s.headTracking) R.string.on else R.string.off))
        findViewById<Button>(R.id.setting_recenter_button).text =
            getString(R.string.setting_recenter_button, s.recenterButton.label)
        findViewById<Button>(R.id.setting_map).text = getString(R.string.setting_map, s.mapTiles.label)
        findViewById<Button>(R.id.setting_way_home_warnings).text =
            getString(R.string.setting_way_home_warnings, getString(if (s.wayHomeWarnings) R.string.on else R.string.off))
        findViewById<Button>(R.id.setting_way_home_alarm).apply {
            text = getString(R.string.setting_way_home_alarm, getString(if (s.wayHomeAlarm) R.string.on else R.string.off))
            isEnabled = s.wayHomeWarnings
        }
        for ((id, kind) in LOG_BOXES) findViewById<android.widget.CheckBox>(id).isChecked = kind in s.logKinds
        val kb = CommandLog.files(this).sumOf { it.length() } / 1024
        findViewById<Button>(R.id.setting_save_log).apply {
            text = getString(R.string.setting_save_log, kb)
            isEnabled = kb > 0
        }
        findViewById<Button>(R.id.setting_clear_log).isEnabled = kb > 0
        val fix = LastFixStore(this).load()
        findViewById<TextView>(R.id.setting_last_fix_value).text =
            fix?.let { HudAlerts.lastFix(it, System.currentTimeMillis()) } ?: getString(R.string.last_fix_none)
    }
}
