/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView

/**
 * The map screen: the moving map's background ([AppSettings.mapTiles], a
 * custom URL, an offline Mapsforge file), a preview of it that can be
 * dragged and zoomed, centred on the Disco's last position, this phone or
 * typed coordinates ([Coordinates]), and the download of the area around
 * the preview's centre for flying without network.
 */
class MapActivity : Activity() {

    private companion object {
        /** Area downloaded ahead: the Disco's 2 km range... rounded down. */
        const val PREFETCH_RADIUS_M = 1500.0
        const val PICK_MAP_FILE = 1
    }

    private var settings = AppSettings()
    private var layer: TileLayer? = null
    private var layerSource: TileSource? = null
    private var centre = MapCentre.How.DISCO
    /** The download in progress, if any. */
    private var prefetch: TileLayer.Prefetch? = null
    private val downloading get() = prefetch != null

    private lateinit var preview: MapPreviewView
    private lateinit var caption: TextView
    private lateinit var status: TextView
    private val finder by lazy {
        MapCentre(this, onFound = { p, how -> centreOn(p, how) }, onStatus = { caption.text = it })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_map)
        settings = AppSettings.load(this)
        preview = findViewById(R.id.map_preview)
        caption = findViewById(R.id.map_center)
        status = findViewById(R.id.setting_download_status)
        preview.radiusMetres = PREFETCH_RADIUS_M
        preview.onMoved = { p ->
            centre = MapCentre.How.MOVED
            saveCentre(p)
            showCaption()
        }
        findViewById<Button>(R.id.setting_map_tiles).setOnClickListener { chooseBackground() }
        findViewById<Button>(R.id.setting_tile_url).setOnClickListener { editTileUrl() }
        findViewById<Button>(R.id.setting_map_file).setOnClickListener { pickMapFile() }
        findViewById<Button>(R.id.map_zoom_in).setOnClickListener { zoomBy(1) }
        findViewById<Button>(R.id.map_zoom_out).setOnClickListener { zoomBy(-1) }
        findViewById<Button>(R.id.map_center_disco).setOnClickListener { finder.disco() }
        findViewById<Button>(R.id.map_center_phone).setOnClickListener { finder.phone() }
        findViewById<Button>(R.id.map_center_coordinates).setOnClickListener { finder.askCoordinates() }
        findViewById<Button>(R.id.map_download).setOnClickListener { if (downloading) stopDownload() else download() }
        restoreCentre()
        refresh()
    }

    override fun onDestroy() {
        // leaving the screen ends the download (the tiles fetched so far stay)
        prefetch?.cancel()
        finder.close()
        layer?.close()
        super.onDestroy()
    }

    // --- the background ---

    private fun chooseBackground() {
        val choices = AppSettings.MapTiles.entries
        AlertDialog.Builder(this)
            .setTitle(R.string.map_section_background)
            .setSingleChoiceItems(choices.map { it.label }.toTypedArray(), settings.mapTiles.ordinal) { d, i ->
                d.dismiss()
                val chosen = choices[i]
                settings = settings.copy(mapTiles = chosen)
                AppSettings.save(this, settings)
                refresh()
                // what that background needs first
                when {
                    chosen == AppSettings.MapTiles.CUSTOM && settings.customTileUrl.isEmpty() -> editTileUrl()
                    chosen == AppSettings.MapTiles.OFFLINE && settings.offlineMapUri.isEmpty() -> pickMapFile()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The custom XYZ URL ({z}, {x}, {y}), e.g. a satellite layer with your key. */
    private fun editTileUrl() {
        val input = EditText(this).apply {
            id = R.id.setting_tile_url_input
            setText(settings.customTileUrl)
            hint = "https://.../{z}/{x}/{y}.png"
            isSingleLine = true
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.custom_tile_url)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                settings = settings.copy(customTileUrl = input.text.toString().trim())
                AppSettings.save(this, settings)
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** A Mapsforge .map file, read in place (it can be several hundred MB). */
    private fun pickMapFile() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(pick, PICK_MAP_FILE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != PICK_MAP_FILE || resultCode != RESULT_OK || uri == null) return
        // keep the right to read it after a restart
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        settings = settings.copy(offlineMapUri = uri.toString(), mapTiles = AppSettings.MapTiles.OFFLINE)
        AppSettings.save(this, settings)
        refresh()
    }

    private fun fileName(uri: String): String = try {
        contentResolver.query(Uri.parse(uri), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri
    } catch (e: Exception) {
        getString(R.string.map_file_unreadable)
    }

    private fun refresh() {
        val s = settings
        findViewById<Button>(R.id.setting_map_tiles).text = getString(R.string.setting_map_tiles, s.mapTiles.label)
        findViewById<Button>(R.id.setting_tile_url).apply {
            visibility = if (s.mapTiles == AppSettings.MapTiles.CUSTOM) View.VISIBLE else View.GONE
            // its key stays off the screen (screenshots, screen sharing); the edit dialog has it
            text = getString(R.string.setting_tile_url, s.customTileUrl.ifEmpty { null }?.let { TileMath.redact(it) } ?: getString(R.string.none))
        }
        findViewById<Button>(R.id.setting_map_file).apply {
            visibility = if (s.mapTiles == AppSettings.MapTiles.OFFLINE) View.VISIBLE else View.GONE
            text = getString(R.string.setting_map_file,
                s.offlineMapUri.ifEmpty { null }?.let { fileName(it) } ?: getString(R.string.none))
        }
        findViewById<TextView>(R.id.map_source_note).setText(when (s.mapTiles) {
            AppSettings.MapTiles.NONE -> R.string.map_note_none
            AppSettings.MapTiles.OSM -> R.string.map_note_osm
            AppSettings.MapTiles.IGN_PHOTO -> R.string.map_note_ign
            AppSettings.MapTiles.CUSTOM -> R.string.map_note_custom
            AppSettings.MapTiles.OFFLINE -> R.string.map_file_hint
            AppSettings.MapTiles.SATELLITE -> R.string.map_note_satellite
        })
        // a new source: a new tile layer for the preview
        val source = s.tileSource()
        if (source != layerSource) {
            // a download was for the previous background
            prefetch?.cancel()
            layer?.close()
            layerSource = source
            layer = source?.let { TileLayer(this, it) { preview.postInvalidate() } }
            preview.tiles = layer
            preview.zoom = preview.zoom
        }
        preview.message = previewMessage()
        showDownloadButton()
        showCaption()
    }

    /** What the empty preview says: what it lacks. */
    private fun previewMessage(): String =
        getString(if (layerSource == null) R.string.map_no_background else R.string.map_no_center)

    // --- the preview's centre ---

    private fun restoreCentre() {
        val saved = MapCentre.saved(this)
        preview.zoom = saved?.zoom ?: MapPreviewView.DEFAULT_ZOOM
        centre = saved?.how ?: MapCentre.How.DISCO
        if (centre == MapCentre.How.DISCO && finder.disco(quiet = true)) return
        if (saved != null) preview.center = saved.point else finder.disco(quiet = true)
    }

    private fun saveCentre(p: GeoPoint) = MapCentre.save(this, p, centre, preview.zoom)

    private fun centreOn(p: GeoPoint, how: MapCentre.How) {
        centre = how
        preview.center = p
        preview.message = previewMessage()
        saveCentre(p)
        showCaption()
    }

    private fun showCaption() {
        // a finished download's line is about the previous centre
        if (!downloading) status.text = ""
        val p = preview.center
        caption.text = when {
            p == null -> ""
            centre == MapCentre.How.DISCO -> getString(R.string.map_center_at_disco, Coordinates.format(p))
            centre == MapCentre.How.PHONE -> getString(R.string.map_center_at_phone, Coordinates.format(p))
            else -> getString(R.string.map_center_at, Coordinates.format(p))
        }
    }

    private fun zoomBy(step: Int) {
        preview.zoom = preview.zoom + step
        preview.center?.let { saveCentre(it) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        finder.onPermissionResult(requestCode, grantResults)
    }

    // --- the download ---

    /** The circle's tiles, for flying where there is no network. */
    private fun download() {
        val source = settings.tileSource()
        val point = preview.center
        when {
            source == null -> status.setText(R.string.download_no_source)
            source.mapFile != null -> status.setText(R.string.download_offline)
            !source.prefetch -> status.setText(R.string.download_not_allowed)
            point == null -> status.setText(R.string.map_no_center)
            else -> {
                val where = Coordinates.format(point)
                status.text = getString(R.string.download_progress, 0, 0, where)
                // the progress is under the button: bring it into view
                findViewById<android.widget.ScrollView>(R.id.map_scroll).let { sv -> sv.post { sv.fullScroll(View.FOCUS_DOWN) } }
                val job = (layer ?: return).prefetch(point, PREFETCH_RADIUS_M) { done, total, ended ->
                    if (isDestroyed) return@prefetch
                    status.text = when {
                        !ended -> getString(R.string.download_progress, done, total, where)
                        done < total -> getString(R.string.download_stopped, done, total, where)
                        else -> getString(R.string.download_done, total, where)
                    }
                    if (ended) {
                        prefetch = null
                        showDownloadButton()
                        preview.invalidate()
                    }
                }
                prefetch = job
                showDownloadButton()
            }
        }
    }

    /** Stops after the tile being fetched; the ones already there stay. */
    private fun stopDownload() {
        prefetch?.cancel()
        findViewById<Button>(R.id.map_download).isEnabled = false
    }

    /** "Download this area", or "Stop the download" while one runs. */
    private fun showDownloadButton() {
        val source = settings.tileSource()
        findViewById<Button>(R.id.map_download).apply {
            setText(if (downloading) R.string.map_download_stop else R.string.map_download)
            isEnabled = downloading || (source != null && source.mapFile == null && source.prefetch)
        }
    }
}
