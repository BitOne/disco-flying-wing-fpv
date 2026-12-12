/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.parrot.drone.groundsdk.GroundSdk
import com.parrot.drone.groundsdk.ManagedGroundSdk
import com.parrot.drone.groundsdk.Ref
import com.parrot.drone.groundsdk.device.DeviceState
import com.parrot.drone.groundsdk.device.Drone
import com.parrot.drone.groundsdk.device.peripheral.DroneFinder
import com.parrot.drone.groundsdk.device.DroneListEntry
import com.parrot.drone.groundsdk.device.RemoteControlListEntry

/**
 * The Discos the SkyController 2 sees, and a connection to one of them
 * (GroundSdk's DroneFinder): pairs the controller with a new or replaced
 * Disco without FreeFlight, or with the PC playing a Disco (make
 * real-sc2). The controller then joins that Disco by itself, and goes back
 * to a Disco it knows when picked here again.
 */
class ControllerDronesActivity : Activity() {

    private lateinit var groundSdk: GroundSdk
    private var rcListRef: Ref<List<RemoteControlListEntry>>? = null
    private var droneListRef: Ref<List<DroneListEntry>>? = null
    private var finderRef: Ref<DroneFinder>? = null
    private var rcUid: String? = null
    private var finder: DroneFinder? = null
    private var connectedName: String? = null
    private var searched = false
    private var connecting: String? = null

    private lateinit var status: TextView
    private lateinit var search: Button
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(24), px(24), px(24))
        }
        fun place(v: View, top: Int, height: Int = LinearLayout.LayoutParams.WRAP_CONTENT) {
            column.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height)
                .apply { topMargin = px(top) })
        }
        TextView(this, null, 0, R.style.Title).apply {
            text = getString(R.string.controller_drones_title)
            place(this, 0)
        }
        status = TextView(this, null, 0, R.style.Card).apply { textSize = 16f; place(this, 24) }
        search = Button(this, null, 0, R.style.Button_Primary).apply {
            text = getString(R.string.controller_drones_search)
            setOnClickListener { finder?.refresh() }
            place(this, 10, px(56))
        }
        TextView(this, null, 0, R.style.SettingNote).apply {
            text = getString(R.string.controller_drones_note)
            place(this, 0)
        }
        TextView(this, null, 0, R.style.Section).apply {
            text = getString(R.string.controller_drones_in_range)
            place(this, 24)
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        place(list, 0)
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })

        groundSdk = ManagedGroundSdk.obtainSession(this)
        rcListRef = groundSdk.getRemoteControlList({ true }) { rcs ->
            val rc = rcs.orEmpty().firstOrNull { it.state.connectionState == DeviceState.ConnectionState.CONNECTED }
            if (rc?.uid != rcUid) watch(rc?.uid)
            render()
        }
        droneListRef = groundSdk.getDroneList({ true }) { drones ->
            val name = drones.orEmpty().firstOrNull { it.state.connectionState == DeviceState.ConnectionState.CONNECTED }?.name
            if (name != null && name == connecting) connecting = null
            connectedName = name
            render()
        }
        render()
    }

    override fun onDestroy() {
        finderRef?.close()
        droneListRef?.close()
        rcListRef?.close()
        super.onDestroy()
    }

    /** Follows the DroneFinder of the connected controller [uid], if any. */
    private fun watch(uid: String?) {
        finderRef?.close()
        finderRef = null
        finder = null
        rcUid = uid
        searched = false
        val rc = uid?.let { groundSdk.getRemoteControl(it) } ?: return
        finderRef = rc.getPeripheral(DroneFinder::class.java) { f ->
            finder = f
            if (f != null && !searched) {
                searched = true
                f.refresh()
            }
            render()
        }
    }

    private fun entries(f: DroneFinder): List<Pair<ControllerDrones.Entry, DroneFinder.DiscoveredDrone>> =
        f.discoveredDrones.filter { it.model == Drone.Model.DISCO }.map {
            ControllerDrones.Entry(it.uid, it.name, it.rssi, it.isKnown,
                ControllerDrones.Security.valueOf(it.connectionSecurity.name)) to it
        }

    private fun render() {
        val f = finder
        search.isEnabled = f != null && f.state == DroneFinder.State.IDLE
        list.removeAllViews()
        if (f == null) {
            status.text = getString(if (rcUid == null) R.string.controller_drones_no_rc else R.string.controller_drones_unsupported)
            return
        }
        val found = entries(f)
        val byUid = found.associate { it.first.uid to it.second }
        val sorted = ControllerDrones.sorted(found.map { it.first }, connectedName)
        status.text = when {
            connecting != null -> getString(R.string.controller_drones_connecting, connecting)
            f.state == DroneFinder.State.SCANNING -> getString(R.string.controller_drones_scanning)
            sorted.isEmpty() -> getString(R.string.controller_drones_none)
            else -> getString(R.string.controller_drones_found, sorted.size)
        }
        for (e in sorted) {
            list.addView(Button(this, null, 0, R.style.SettingRow).apply {
                text = ControllerDrones.label(e, connectedName)
                isEnabled = e.name != connectedName && connecting == null
                setOnClickListener { byUid[e.uid]?.let { connect(e, it) } }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = (6 * resources.displayMetrics.density).toInt() })
        }
    }

    /** Asks the controller to join [drone], with its password if it needs one. */
    private fun connect(e: ControllerDrones.Entry, drone: DroneFinder.DiscoveredDrone) {
        val f = finder ?: return
        if (!ControllerDrones.needsPassword(e)) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.controller_drones_confirm, e.name))
                .setMessage(R.string.controller_drones_confirm_note)
                .setPositiveButton(R.string.controller_drones_connect) { _, _ ->
                    if (f.connect(drone)) connecting = e.name
                    render()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.controller_drones_password, e.name))
            .setMessage(R.string.controller_drones_confirm_note)
            .setView(input)
            .setPositiveButton(R.string.controller_drones_connect) { _, _ ->
                if (f.connect(drone, input.text.toString())) connecting = e.name
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
