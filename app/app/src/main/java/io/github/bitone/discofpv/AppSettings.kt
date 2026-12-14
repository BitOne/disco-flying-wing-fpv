/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context

/**
 * User settings (the settings screen), independent of the views:
 * - [mapButton]: the controller button that brings the moving map into
 *   view, [mapHold] while held (else each press toggles it);
 * - [rememberLastFix]: keep the last GPS position across sessions, to find
 *   the Disco after a loss;
 * - [headsetHudPercent]: size of the HUD area in the headset, in percent of
 *   the video: only the middle of the picture is seen through the lenses;
 * - [mapTiles], [customTileUrl], [offlineMapUri]: what the moving map shows
 *   under its trail (the last one a Mapsforge map file, for no network);
 * - [headTracking]: in the headset, the head points the (digital) camera;
 *   [recenterButton] brings the centred view back in front of the eyes;
 * - [wayHomeWarnings]: the wind and battery warnings for the way home
 *   (FlightEstimator); [wayHomeAlarm]: the phone vibrates and beeps with
 *   them (WarningAlarm);
 * - [logKinds]: the kinds of lines written to the diagnosis log
 *   ([CommandLog]); none, no log.
 */
data class AppSettings(
    val mapButton: MapButton = MapButton.REAR_RIGHT,
    val mapHold: Boolean = false,
    val rememberLastFix: Boolean = true,
    val headsetHudPercent: Int = DEFAULT_HUD_PERCENT,
    val mapTiles: MapTiles = MapTiles.NONE,
    val customTileUrl: String = "",
    val offlineMapUri: String = "",
    val headTracking: Boolean = true,
    val recenterButton: MapButton = MapButton.REAR_LEFT,
    val logKinds: Set<LogKind> = emptySet(),
    val wayHomeWarnings: Boolean = true,
    val wayHomeAlarm: Boolean = true,
) {
    /** Map backgrounds. */
    enum class MapTiles(val label: String) {
        NONE("none"),
        OSM("OpenStreetMap"),
        IGN_PHOTO("IGN aerial photos (France)"),
        CUSTOM("custom URL"),
        OFFLINE("offline map file"),
        SATELLITE("satellite (best available)");

        fun next(): MapTiles = entries[(ordinal + 1) % entries.size]
    }

    /** The tile source to use, or null for none. */
    fun tileSource(): TileSource? = when (mapTiles) {
        MapTiles.NONE -> null
        MapTiles.OSM -> TileSource.OSM
        MapTiles.IGN_PHOTO -> TileSource.IGN_PHOTO
        MapTiles.SATELLITE -> TileSource.SATELLITE
        MapTiles.OFFLINE -> offlineMapUri.takeIf { it.isNotEmpty() }?.let { TileSource.offline(it) }
        MapTiles.CUSTOM -> customTileUrl.takeIf { it.contains("{z}") }?.let { TileSource.custom(it) }
    }

    /** Controller buttons free for the app (not flight actions). */
    enum class MapButton(val label: String) {
        NONE("none"),
        B("B"),
        A("A"),
        REAR_LEFT("rear left"),
        REAR_RIGHT("rear right");

        fun next(): MapButton = entries[(ordinal + 1) % entries.size]
    }

    fun nextHudPercent(): AppSettings =
        copy(headsetHudPercent = if (headsetHudPercent >= MAX_HUD_PERCENT) MIN_HUD_PERCENT else headsetHudPercent + 10)

    companion object {
        const val DEFAULT_HUD_PERCENT = 60
        const val MIN_HUD_PERCENT = 40
        const val MAX_HUD_PERCENT = 100
        private const val PREFS = "settings"

        fun load(context: Context): AppSettings {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return AppSettings(
                mapButton = MapButton.entries.firstOrNull { it.name == p.getString("map_button", null) } ?: MapButton.REAR_RIGHT,
                mapHold = p.getBoolean("map_hold", false),
                rememberLastFix = p.getBoolean("remember_last_fix", true),
                headsetHudPercent = p.getInt("headset_hud_percent", DEFAULT_HUD_PERCENT)
                    .coerceIn(MIN_HUD_PERCENT, MAX_HUD_PERCENT),
                mapTiles = MapTiles.entries.firstOrNull { it.name == p.getString("map_tiles", null) } ?: MapTiles.NONE,
                customTileUrl = p.getString("custom_tile_url", "") ?: "",
                offlineMapUri = p.getString("offline_map_uri", "") ?: "",
                headTracking = p.getBoolean("head_tracking", true),
                recenterButton = MapButton.entries.firstOrNull { it.name == p.getString("recenter_button", null) }
                    ?: MapButton.REAR_LEFT,
                logKinds = p.getStringSet("log_kinds", null)
                    ?.mapNotNull { n -> LogKind.entries.firstOrNull { it.name == n } }?.toSet()
                    ?: if (p.getBoolean("log_commands", false)) LogKind.entries.toSet() else emptySet(),
                wayHomeWarnings = p.getBoolean("way_home_warnings", true),
                wayHomeAlarm = p.getBoolean("way_home_alarm", true),
            )
        }

        fun save(context: Context, s: AppSettings) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("map_button", s.mapButton.name)
                .putBoolean("map_hold", s.mapHold)
                .putBoolean("remember_last_fix", s.rememberLastFix)
                .putInt("headset_hud_percent", s.headsetHudPercent)
                .putString("map_tiles", s.mapTiles.name)
                .putString("custom_tile_url", s.customTileUrl)
                .putString("offline_map_uri", s.offlineMapUri)
                .putBoolean("head_tracking", s.headTracking)
                .putString("recenter_button", s.recenterButton.name)
                .putStringSet("log_kinds", s.logKinds.map { it.name }.toSet())
                .putBoolean("way_home_warnings", s.wayHomeWarnings)
                .putBoolean("way_home_alarm", s.wayHomeAlarm)
                .apply()
        }
    }
}
