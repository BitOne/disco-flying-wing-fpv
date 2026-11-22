/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import com.parrot.drone.groundsdk.GroundSdk
import com.parrot.drone.groundsdk.ManagedGroundSdk
import com.parrot.drone.groundsdk.Ref
import com.parrot.drone.groundsdk.device.Drone
import com.parrot.drone.groundsdk.device.instrument.FlyingIndicators
import com.parrot.drone.groundsdk.device.instrument.Gps
import com.parrot.drone.groundsdk.device.peripheral.Geofence
import com.parrot.drone.groundsdk.device.pilotingitf.Activable
import com.parrot.drone.groundsdk.device.pilotingitf.FlightPlanPilotingItf
import com.parrot.drone.groundsdk.device.pilotingitf.ReturnHomePilotingItf
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Flight plans (T9.8), free: waypoints tapped on the map at a height
 * above the take-off point, what to do at the end (return home, land,
 * circle there), the route's length and time, checked against the
 * Disco's flying zone; uploaded as a MAVLink file and started, paused
 * (the Disco circles where it is) and resumed (GroundSdk's
 * FlightPlanPilotingItf); a new start plays it from the beginning.
 *
 * Plans are kept on the phone, several of them ([PlanLibrary]), and can
 * be edited without a Disco, and exported as QGroundControl `.plan`
 * files ([PlanFiles]). Each waypoint can change the speed, circle a
 * while and start or stop the camera (what the Disco's firmware plays,
 * NOTES.md section 42). A plan far from the Disco asks before starting,
 * one out of its range or flying zone is refused ([FlightPlan.startCheck]).
 */
class FlightPlanActivity : Activity() {

    private var groundSdk: GroundSdk? = null
    private val refs = mutableListOf<Ref<*>>()
    private var layer: TileLayer? = null

    private var plan = FlightPlan()
    private lateinit var library: PlanLibrary
    private var planName = ""
    private lateinit var nameRow: Button
    private lateinit var linkRow: Button
    private var itf: FlightPlanPilotingItf? = null
    private var geofence: Geofence? = null
    private var landed = true
    private var discoPosition: GeoPoint? = null
    private var centreHow: MapCentre.How? = null
    /** The pilot placed the map (or the plan has waypoints): a Disco fix no longer moves it. */
    private var chosen = false
    /** Centred once on the connected Disco. */
    private var autoCentred = false
    private lateinit var caption: TextView
    private val finder by lazy {
        MapCentre(this, onFound = { p, how -> centreOn(p, how) }, onStatus = { caption.text = it })
    }
    private var homePosition: GeoPoint? = null
    /** Start once the upload is done. */
    private var startAfterUpload = false

    private lateinit var map: PlanMapView
    private lateinit var summary: TextView
    private lateinit var warnings: TextView
    private lateinit var points: LinearLayout
    private lateinit var endRow: Button
    private lateinit var status: TextView
    private lateinit var start: Button
    private lateinit var pause: Button

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        library = PlanLibrary(File(filesDir, "plans"), object : PlanLibrary.Prefs {
            private val prefs = getSharedPreferences(LIBRARY_PREFS, Context.MODE_PRIVATE)
            override fun get(key: String) = prefs.getString(key, null)
            override fun put(key: String, value: String?) { prefs.edit().putString(key, value).apply() }
        })
        library.open(legacyPlan()).let { (name, p) -> planName = name; plan = p }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(24), px(24), px(24))
        }
        fun place(v: View, top: Int, height: Int = LinearLayout.LayoutParams.WRAP_CONTENT) =
            column.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height)
                .apply { topMargin = px(top) })
        fun button(label: String, style: Int = R.style.Button_Secondary, onClick: () -> Unit) =
            Button(this, null, 0, style).apply { text = label; setOnClickListener { onClick() } }

        place(TextView(this, null, 0, R.style.Title).apply { text = getString(R.string.plan_title) }, 0)
        place(TextView(this, null, 0, R.style.SettingNote).apply { text = getString(R.string.plan_hint) }, 8)
        nameRow = Button(this, null, 0, R.style.SettingRow).apply {
            id = R.id.plan_name
            setOnClickListener { planActions() }
        }.also { place(it, 12) }
        place(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for ((label, action) in listOf(
                getString(R.string.plan_open) to { openPlan() },
                getString(R.string.plan_new) to { newPlan() },
            )) {
                addView(button(label) { action() }, LinearLayout.LayoutParams(0, px(44), 1f).apply { marginEnd = px(4) })
            }
        }, 4)
        map = PlanMapView(this).apply {
            noPosition = getString(R.string.plan_no_position)
            message = getString(R.string.plan_no_background)
            onTap = { p -> addWaypoint(p) }
            onMoved = { p -> centreOn(p, MapCentre.How.MOVED) }
        }
        place(map, 12, px(340))
        fun row(vararg actions: Pair<String, () -> Unit>) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for ((label, action) in actions) {
                addView(button(label) { action() },
                    LinearLayout.LayoutParams(0, px(44), 1f).apply { marginEnd = px(4) })
            }
        }
        place(row(
            getString(R.string.minus) to { zoomBy(-1) },
            getString(R.string.plus) to { zoomBy(1) },
            getString(R.string.plan_undo) to { setPlan(plan.copy(waypoints = plan.waypoints.dropLast(1))) },
        ), 8)
        // the same ways to find the field as the map screen: no Disco needed
        place(row(
            getString(R.string.plan_center_disco) to { centreOnDisco() },
            getString(R.string.plan_center_phone) to { finder.phone() },
            getString(R.string.plan_center_coordinates) to { finder.askCoordinates() },
        ), 4)
        caption = TextView(this, null, 0, R.style.SettingNote).also { place(it, 4) }
        summary = TextView(this, null, 0, R.style.Card).also { place(it, 12) }
        warnings = TextView(this, null, 0, R.style.SettingNote).apply {
            setTextColor(getColor(R.color.accent))
        }.also { place(it, 4) }
        endRow = Button(this, null, 0, R.style.SettingRow).apply {
            setOnClickListener {
                setPlan(plan.copy(end = FlightPlan.End.values()[(plan.end.ordinal + 1) % FlightPlan.End.values().size]))
            }
        }.also { place(it, 8) }
        points = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { place(it, 4) }
        place(button(getString(R.string.plan_clear)) { confirmClear() }, 8, px(44))
        place(TextView(this, null, 0, R.style.Section).apply { text = getString(R.string.plan_section_fly) }, 20)
        linkRow = Button(this, null, 0, R.style.SettingRow).apply {
            setOnClickListener {
                itf?.returnHomeOnDisconnect?.let { s -> if (s.isMutable) s.isEnabled = !s.isEnabled }
            }
        }.also { place(it, 4) }
        status = TextView(this, null, 0, R.style.Card).also { place(it, 4) }
        start = button(getString(R.string.plan_start), R.style.Button_Primary) { confirmStart() }.also { place(it, 10, px(52)) }
        pause = button(getString(R.string.plan_pause)) { itf?.let { if (it.state == Activable.State.ACTIVE) it.deactivate() else it.activate(false) } }
            .also { place(it, 8, px(48)) }
        place(TextView(this, null, 0, R.style.SettingNote).apply { text = getString(R.string.plan_pause_note) }, 6)
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })

        AppSettings.load(this).tileSource()?.let { src ->
            layer = TileLayer(this, src) { map.postInvalidate() }
            map.tiles = layer
        }
        // the plan where it is; else the connected Disco once it reports
        // (below); else where the map screen (or this one) was last
        // centred; else where the Disco was last seen
        val saved = MapCentre.saved(this)
        saved?.zoom?.let { map.zoom = it }
        chosen = plan.waypoints.isNotEmpty()
        map.center = plan.waypoints.firstOrNull()?.point ?: saved?.point
        if (intent.getStringExtra(DroneScreenActivity.EXTRA_DRONE_UID) == null) {
            map.center = map.center ?: LastFixStore(this).load()?.point
        }
        showCaption(saved?.how)
        intent.getStringExtra(DroneScreenActivity.EXTRA_DRONE_UID)?.let { uid ->
            val sdk = ManagedGroundSdk.obtainSession(this)
            groundSdk = sdk
            sdk.getDrone(uid) { finish() }?.let { watch(it) }
        }
        setPlan(plan)
    }

    private fun watch(drone: Drone) {
        refs += drone.getPilotingItf(FlightPlanPilotingItf::class.java) { itf = it; onItf(it) }
        refs += drone.getPeripheral(Geofence::class.java) { geofence = it; render() }
        refs += drone.getInstrument(FlyingIndicators::class.java) {
            landed = it == null || it.state == FlyingIndicators.State.LANDED
            render()
        }
        refs += drone.getInstrument(Gps::class.java) { g ->
            val l = g?.lastKnownLocation()
            discoPosition = if (g?.isFixed == true && l != null) GeoPoint(l.latitude, l.longitude) else null
            map.disco = discoPosition
            if (!chosen && !autoCentred) discoPosition?.let { showDisco(it) }
        }
        refs += drone.getPilotingItf(ReturnHomePilotingItf::class.java) { r ->
            homePosition = r?.homeLocation?.let { GeoPoint(it.latitude, it.longitude) }
            map.home = homePosition
            if (!chosen && !autoCentred) homePosition?.let { showDisco(it) }
            render()
        }
    }

    /** The live Disco (or its home); else its last saved position. */
    private fun centreOnDisco() {
        val live = discoPosition ?: homePosition
        if (live != null) centreOn(live, MapCentre.How.DISCO) else finder.disco()
    }

    /**
     * The connected Disco, once, before the pilot chose a place: not saved
     * (the field may be elsewhere), and not followed after (the map would
     * move under the pilot's finger).
     */
    private fun showDisco(p: GeoPoint) {
        autoCentred = true
        map.center = p
        showCaption(MapCentre.How.DISCO)
    }

    /** Centres the map, and the map screen with it (one shared centre). */
    private fun centreOn(p: GeoPoint, how: MapCentre.How) {
        chosen = true
        map.center = p
        MapCentre.save(this, p, how, map.zoom)
        showCaption(how)
    }

    private fun zoomBy(step: Int) {
        map.zoom = map.zoom + step
        if (chosen) map.center?.let { MapCentre.save(this, it, centreHow ?: MapCentre.How.MOVED, map.zoom) }
    }

    private fun showCaption(how: MapCentre.How?) {
        centreHow = how
        val p = map.center
        caption.text = when {
            p == null -> getString(R.string.plan_no_position_hint)
            how == MapCentre.How.DISCO -> getString(R.string.map_center_at_disco, Coordinates.format(p))
            how == MapCentre.How.PHONE -> getString(R.string.map_center_at_phone, Coordinates.format(p))
            else -> getString(R.string.map_center_at, Coordinates.format(p))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        finder.onPermissionResult(requestCode, grantResults)
    }

    override fun onDestroy() {
        finder.close()
        refs.forEach { it.close() }
        layer?.close()
        super.onDestroy()
    }

    private fun setPlan(p: FlightPlan) {
        plan = p
        library.save(planName, p)
        map.plan = p
        render()
    }

    /** The one plan kept in the preferences before the library, if any (then removed). */
    private fun legacyPlan(): FlightPlan? {
        val prefs = getSharedPreferences("flight_plan", Context.MODE_PRIVATE)
        if (!prefs.contains("points")) return null
        val p = FlightPlan.parse(prefs.getString("points", null), prefs.getString("end", null))
        prefs.edit().clear().apply()
        return p
    }

    /** Opens [name]: the map moves to it. */
    private fun switchTo(name: String) {
        planName = name
        library.setCurrent(name)
        plan = library.load(name)
        map.plan = plan
        plan.waypoints.firstOrNull()?.let { centreOn(it.point, MapCentre.How.MOVED) }
        render()
    }

    private fun openPlan() {
        val names = library.names()
        AlertDialog.Builder(this)
            .setTitle(R.string.plan_open_title)
            .setSingleChoiceItems(names.toTypedArray(), names.indexOf(planName)) { d, i ->
                d.dismiss()
                switchTo(names[i])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun newPlan() {
        val name = library.newName()
        library.save(name, FlightPlan())
        switchTo(name)
    }

    /** Rename, copy, delete, export the open plan. */
    private fun planActions() {
        val actions = listOf(
            getString(R.string.plan_rename) to { askName(R.string.plan_rename, planName) { to ->
                if (to == planName) return@askName true
                if (library.rename(planName, to)) { planName = to; render(); true } else false
            } },
            getString(R.string.plan_duplicate) to {
                val copy = library.freeName("$planName copy")
                library.save(copy, plan)
                switchTo(copy)
            },
            getString(R.string.plan_export) to { pickExport() },
            getString(R.string.plan_delete) to { confirmDelete() },
        )
        AlertDialog.Builder(this)
            .setTitle(planName)
            .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** A name typed for the plan; [apply] says whether it was taken (a name in use is refused). */
    private fun askName(title: Int, current: String, apply: (String) -> Boolean) {
        val input = EditText(this).apply {
            id = R.id.plan_name_input
            setText(current)
            isSingleLine = true
            setSelectAllOnFocus(true)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = PlanLibrary.clean(input.text.toString())
                if (name.isEmpty() || !apply(name)) input.error = getString(R.string.plan_name_taken)
                else dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.plan_delete_confirm, planName))
            .setPositiveButton(R.string.plan_delete_yes) { _, _ ->
                library.delete(planName)
                library.open(null).let { (name, _) -> switchTo(name) }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --- export ---

    private fun pickExport() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_TITLE, planName + PlanLibrary.EXT)
            inDownloads()
        }, EXPORT)
    }

    /** The picker opens in Downloads. */
    private fun Intent.inDownloads() {
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                Uri.parse("content://com.android.providers.downloads.documents/root/downloads"))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        if (requestCode != EXPORT) return
        val ok = runCatching {
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(PlanFiles.write(plan).toByteArray()) }
        }.isSuccess
        notice(getString(if (ok) R.string.plan_exported else R.string.plan_export_failed))
    }

    private fun notice(text: String) {
        caption.text = text
    }

    private fun addWaypoint(p: GeoPoint) {
        chosen = true
        val alt = plan.waypoints.lastOrNull()?.altitude ?: FlightPlan.DEFAULT_ALTITUDE
        setPlan(plan.copy(waypoints = plan.waypoints + FlightPlan.Waypoint(p, alt)))
    }

    private fun onItf(f: FlightPlanPilotingItf?) {
        if (f != null && startAfterUpload && f.latestUploadState == FlightPlanPilotingItf.UploadState.UPLOADED
            && f.state == Activable.State.IDLE) {
            startAfterUpload = false
            f.activate(true)
        }
        if (f?.latestUploadState == FlightPlanPilotingItf.UploadState.FAILED) startAfterUpload = false
        render()
    }

    private fun render() {
        nameRow.text = getString(R.string.plan_name, planName)
        val home = homePosition ?: discoPosition
        val length = plan.length(home)
        val count = resources.getQuantityString(R.plurals.plan_waypoints, plan.waypoints.size, plan.waypoints.size)
        summary.text = when {
            plan.waypoints.isEmpty() -> getString(R.string.plan_empty)
            home == null -> getString(R.string.plan_summary_no_home, count, HudFormat.distance(length))
            else -> getString(R.string.plan_summary, count, HudFormat.distance(length),
                FlightTrack.duration(plan.duration(home).toLong()))
        }
        val g = geofence
        val problems = plan.problems(home, g?.maxAltitude()?.value, g?.maxDistance()?.value,
            g?.mode()?.value == Geofence.Mode.CYLINDER)
        warnings.text = problems.joinToString("\n")
        warnings.visibility = if (problems.isEmpty()) View.GONE else View.VISIBLE
        endRow.text = getString(R.string.plan_end, getString(when (plan.end) {
            FlightPlan.End.RETURN_HOME -> R.string.plan_end_home
            FlightPlan.End.LAND -> R.string.plan_end_land
            FlightPlan.End.CIRCLE -> R.string.plan_end_circle
        }))
        points.removeAllViews()
        plan.waypoints.forEachIndexed { i, w ->
            points.addView(Button(this, null, 0, R.style.SettingRow).apply {
                text = String.format(Locale.US, "%d. %.5f %.5f, %s", i + 1, w.point.latitude, w.point.longitude,
                    plan.describe(w))
                setOnClickListener { editWaypoint(i) }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(4) })
        }

        val f = itf
        val rth = f?.returnHomeOnDisconnect
        linkRow.visibility = if (rth == null) View.GONE else View.VISIBLE
        linkRow.isEnabled = rth?.isMutable == true
        linkRow.text = getString(R.string.plan_link_lost, getString(
            if (rth?.isEnabled == true) R.string.plan_link_home else R.string.plan_link_continue))
        val done = f?.let { plan.waypointDone(it.latestMissionItemExecuted) } ?: 0
        map.done = done
        status.text = when {
            groundSdk == null || f == null -> getString(R.string.plan_no_disco)
            f.state == Activable.State.ACTIVE -> getString(R.string.plan_flying, done, plan.waypoints.size)
            f.isPaused -> getString(R.string.plan_paused, done, plan.waypoints.size)
            plan.finished(f.latestMissionItemExecuted) -> getString(when (plan.end) {
                FlightPlan.End.RETURN_HOME -> R.string.plan_done_home
                FlightPlan.End.LAND -> R.string.plan_done_land
                FlightPlan.End.CIRCLE -> R.string.plan_done_circle
            }, plan.waypoints.size)
            f.latestUploadState == FlightPlanPilotingItf.UploadState.UPLOADING -> getString(R.string.plan_uploading)
            f.latestUploadState == FlightPlanPilotingItf.UploadState.FAILED -> getString(R.string.plan_upload_failed)
            f.latestActivationError == FlightPlanPilotingItf.ActivationError.WAYPOINT_BEYOND_GEOFENCE ->
                getString(R.string.plan_beyond_geofence)
            f.latestActivationError == FlightPlanPilotingItf.ActivationError.INCORRECT_FLIGHT_PLAN_FILE ->
                getString(R.string.plan_bad_file)
            else -> {
                val reasons = f.unavailabilityReasons - FlightPlanPilotingItf.UnavailabilityReason.MISSING_FLIGHT_PLAN_FILE
                if (reasons.isEmpty()) getString(R.string.plan_ready)
                else getString(R.string.plan_unavailable, reasons.joinToString(", ") {
                    it.name.replace('_', ' ').lowercase(Locale.US)
                })
            }
        }
        val active = f?.state == Activable.State.ACTIVE
        start.isEnabled = f != null && plan.waypoints.isNotEmpty() && !active && !startAfterUpload
        pause.isEnabled = f != null && (active || f.isPaused)
        pause.text = getString(if (f?.isPaused == true && !active) R.string.plan_resume else R.string.plan_pause)
    }

    /** Height, speed, circling and camera at waypoint [i]; or removes it. */
    private fun editWaypoint(i: Int) {
        val w = plan.waypoints.getOrNull(i) ?: return
        val pad = px(20)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        fun field(viewId: Int, label: Int, value: String, decimal: Boolean = false, hint: String? = null): EditText {
            box.addView(TextView(this, null, 0, R.style.SettingNote).apply { setText(label) })
            return EditText(this).apply {
                id = viewId
                inputType = InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
                setText(value)
                this.hint = hint
                isSingleLine = true
                setSelectAllOnFocus(true)
            }.also { box.addView(it) }
        }
        val altitude = field(R.id.plan_wp_altitude, R.string.plan_altitude, w.altitude.roundToInt().toString())
        val speed = field(R.id.plan_wp_speed, R.string.plan_speed, w.speed?.roundToInt()?.toString() ?: "", hint = getString(R.string.plan_speed_keep))
        val circle = field(R.id.plan_wp_circle, R.string.plan_circle, if (w.circleSeconds > 0) w.circleSeconds.toString() else "", hint = "0")
        box.addView(TextView(this, null, 0, R.style.SettingNote).apply { setText(R.string.plan_camera) })
        val cameras = FlightPlan.Camera.values()
        val labels = listOf(R.string.plan_camera_none, R.string.plan_camera_video_start, R.string.plan_camera_video_stop,
            R.string.plan_camera_photos_start, R.string.plan_camera_photos_stop)
        val group = RadioGroup(this)
        cameras.forEachIndexed { k, c ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId()
                setText(labels[k])
                isChecked = c == w.camera
                tag = c
            })
        }
        box.addView(group)
        val interval = field(R.id.plan_wp_interval, R.string.plan_photo_interval, formatNumber(w.photoInterval), decimal = true)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.plan_waypoint_title, i + 1))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val camera = group.findViewById<RadioButton>(group.checkedRadioButtonId)?.tag as? FlightPlan.Camera ?: w.camera
                val edited = w.copy(
                    altitude = altitude.text.toString().toDoubleOrNull()?.coerceIn(0.0, 500.0) ?: w.altitude,
                    speed = speed.text.toString().toDoubleOrNull()?.coerceIn(FlightPlan.MIN_SPEED, FlightPlan.MAX_SPEED),
                    circleSeconds = circle.text.toString().toIntOrNull()?.coerceIn(0, FlightPlan.MAX_CIRCLE_S) ?: 0,
                    camera = camera,
                    photoInterval = interval.text.toString().replace(',', '.').toDoubleOrNull()?.coerceIn(1.0, 60.0) ?: w.photoInterval,
                )
                setPlan(plan.copy(waypoints = plan.waypoints.toMutableList().also { it[i] = edited }))
            }
            .setNeutralButton(R.string.plan_remove) { _, _ ->
                setPlan(plan.copy(waypoints = plan.waypoints.filterIndexed { j, _ -> j != i }))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun formatNumber(v: Double) = if (v == v.roundToInt().toDouble()) v.roundToInt().toString() else String.format(Locale.US, "%.1f", v)

    private fun confirmClear() {
        if (plan.waypoints.isEmpty()) return
        AlertDialog.Builder(this)
            .setMessage(R.string.plan_clear_confirm)
            .setPositiveButton(R.string.plan_clear_yes) { _, _ -> setPlan(plan.copy(waypoints = emptyList())) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmStart() {
        val f = itf ?: return
        val g = geofence
        val check = plan.startCheck(discoPosition ?: homePosition, g?.maxDistance()?.value,
            g?.mode()?.value == Geofence.Mode.CYLINDER)
        if (check is FlightPlan.StartCheck.Refuse) {
            AlertDialog.Builder(this)
                .setTitle(R.string.plan_refused)
                .setMessage(when (check.why) {
                    FlightPlan.StartCheck.Why.EMPTY -> getString(R.string.plan_empty)
                    FlightPlan.StartCheck.Why.NO_POSITION -> getString(R.string.plan_refused_position)
                    FlightPlan.StartCheck.Why.OUT_OF_RANGE -> getString(R.string.plan_refused_range,
                        HudFormat.distance(check.farthest), HudFormat.distance(FlightPlan.RANGE_M))
                    FlightPlan.StartCheck.Why.BEYOND_ZONE -> getString(R.string.plan_refused_zone,
                        HudFormat.distance(check.farthest), HudFormat.distance(check.limit))
                })
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val message = buildString {
            if (check is FlightPlan.StartCheck.Warn) {
                append(getString(R.string.plan_start_far, HudFormat.distance(check.distance))).append("\n\n")
            }
            append(getString(if (landed) R.string.plan_start_landed else R.string.plan_start_flying))
            val problems = warnings.text
            if (problems.isNotEmpty()) append("\n\n").append(problems)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.plan_start)
            .setMessage(message)
            .setPositiveButton(R.string.plan_start_yes) { _, _ ->
                val file = File(cacheDir, "flightPlan.mavlink")
                file.writeText(plan.mavlinkFile())
                startAfterUpload = true
                f.uploadFlightPlan(file)
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private companion object {
        const val EXPORT = 2
        const val LIBRARY_PREFS = "flight_plans"
    }
}
