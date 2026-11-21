/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Where a map is looked at, shared by the map screen and the flight plan
 * screen: the Disco's last position ([LastFixStore]), this phone's position,
 * or typed coordinates ([Coordinates]). The centre chosen on one screen is
 * saved ([save], [saved]) and the other starts there, so a plan can be
 * drawn at the flying field before the Disco is on.
 *
 * [onFound] gets each position found; [onStatus] what is going on (looking,
 * no permission, no position), for the line under the map.
 */
class MapCentre(
    private val activity: Activity,
    private val onFound: (GeoPoint, How) -> Unit,
    private val onStatus: (String) -> Unit,
) {
    /** What a map is centred on, for its caption. */
    enum class How { DISCO, PHONE, COORDINATES, MOVED }

    data class Saved(val point: GeoPoint, val how: How, val zoom: Int?)

    private val prefs get() = prefs(activity)
    private var cancelLocate: (() -> Unit)? = null

    /** The Disco's last GPS position (saved as it flies); false if there is none. */
    fun disco(quiet: Boolean = false): Boolean {
        val fix = LastFixStore(activity).load()
        if (fix == null) {
            if (!quiet) onStatus(activity.getString(R.string.last_fix_none))
            return false
        }
        onFound(fix.point, How.DISCO)
        return true
    }

    /** Latitude and longitude typed or pasted (see [Coordinates]); the last ones are offered again. */
    fun askCoordinates() {
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val input = EditText(activity).apply {
            id = R.id.setting_coordinates_input
            setText(prefs.getString("coordinates", ""))
            hint = activity.getString(R.string.coordinates_hint)
            isSingleLine = true
            // typing replaces the offered ones
            setSelectAllOnFocus(true)
        }
        val help = TextView(activity, null, 0, R.style.SettingNote).apply {
            setPadding(0, pad / 2, 0, 0)
            setText(R.string.coordinates_help)
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
            addView(help)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.coordinates_title)
            .setView(box)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            // stays open on a typo, saying what it expects
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = input.text.toString()
                val point = Coordinates.parse(text)
                if (point == null) {
                    help.setText(R.string.coordinates_invalid)
                    help.setTextColor(activity.getColor(R.color.accent))
                } else {
                    prefs.edit().putString("coordinates", text.trim()).apply()
                    dialog.dismiss()
                    onFound(point, How.COORDINATES)
                }
            }
        }
        dialog.show()
    }

    /** This phone's own position: at the flying field, before the Disco is on. */
    fun phone() {
        val perms = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (perms.none { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
            activity.requestPermissions(perms, LOCATION_PERMISSION)
            return
        }
        locatePhone()
    }

    /** To call from the activity's onRequestPermissionsResult. */
    fun onPermissionResult(requestCode: Int, grantResults: IntArray) {
        if (requestCode != LOCATION_PERMISSION) return
        if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) locatePhone()
        else onStatus(activity.getString(R.string.download_no_permission))
    }

    /** Stops looking for the phone's position (the screen closes). */
    fun close() {
        cancelLocate?.invoke()
        cancelLocate = null
    }

    /**
     * Asks every enabled source at once (fused, network, GPS) and takes the
     * first answer: a GPS alone can need minutes for a first fix after the
     * permission is granted, where the network answers in a second.
     */
    @Suppress("MissingPermission", "DEPRECATION")
    private fun locatePhone() {
        close()
        val lm = activity.getSystemService(LocationManager::class.java)
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }
        val providers = candidates.filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) {
            onStatus(activity.getString(R.string.download_no_location))
            return
        }
        // a recent position is enough for a map's centre
        val recent = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < PHONE_FIX_MAX_AGE_MS }
            .maxByOrNull { it.time }
        if (recent != null) {
            onFound(GeoPoint(recent.latitude, recent.longitude), How.PHONE)
            return
        }
        onStatus(activity.getString(R.string.download_locating))
        val main = Handler(Looper.getMainLooper())
        val cancels = mutableListOf<() -> Unit>()
        var waiting = providers.size
        var answered = false
        fun stop() {
            answered = true
            main.removeCallbacksAndMessages(null)
            cancels.forEach { runCatching { it() } }
        }
        cancelLocate = { stop() }
        fun finish(loc: Location?) {
            stop()
            cancelLocate = null
            if (activity.isDestroyed) return
            if (loc == null) onStatus(activity.getString(R.string.download_no_location))
            else onFound(GeoPoint(loc.latitude, loc.longitude), How.PHONE)
        }
        fun answer(loc: Location?) {
            if (answered) return
            if (loc != null) finish(loc)
            else if (--waiting == 0) finish(null)
        }
        for (provider in providers) {
            try {
                if (Build.VERSION.SDK_INT >= 30) {
                    val cancel = android.os.CancellationSignal()
                    cancels += { cancel.cancel() }
                    lm.getCurrentLocation(provider, cancel, activity.mainExecutor) { answer(it) }
                } else {
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) = answer(location)
                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
                        override fun onProviderEnabled(p: String) {}
                        override fun onProviderDisabled(p: String) {}
                    }
                    cancels += { lm.removeUpdates(listener) }
                    lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                }
            } catch (e: Exception) {
                // e.g. GPS refused with the approximate permission only (before Android 12)
                answer(null)
            }
        }
        if (!answered) main.postDelayed({ if (!answered) finish(null) }, PHONE_FIX_TIMEOUT_MS)
    }

    companion object {
        const val LOCATION_PERMISSION = 2
        /** A phone position older than this is looked for again. */
        const val PHONE_FIX_MAX_AGE_MS = 2 * 60_000L
        const val PHONE_FIX_TIMEOUT_MS = 30_000L
        /** The map screen's preferences, where it always kept its centre. */
        const val PREFS = "map_screen"

        private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        /** The centre last chosen on either screen, if any. */
        fun saved(c: Context): Saved? {
            val p = prefs(c)
            if (!p.contains("lat")) return null
            val how = runCatching { How.valueOf(p.getString("centre", "") ?: "") }.getOrDefault(How.MOVED)
            val zoom = if (p.contains("zoom")) p.getInt("zoom", 0) else null
            return Saved(GeoPoint(Double.fromBits(p.getLong("lat", 0)), Double.fromBits(p.getLong("lon", 0))), how, zoom)
        }

        fun save(c: Context, point: GeoPoint, how: How, zoom: Int? = null) {
            prefs(c).edit()
                .putLong("lat", point.latitude.toBits())
                .putLong("lon", point.longitude.toBits())
                .putString("centre", how.name)
                .apply { if (zoom != null) putInt("zoom", zoom) }
                .apply()
        }
    }
}
