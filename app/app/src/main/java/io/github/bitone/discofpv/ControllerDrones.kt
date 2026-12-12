/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

/**
 * The Discos the SkyController 2 sees (GroundSdk's DroneFinder): their
 * order and how each one reads on [ControllerDronesActivity].
 */
object ControllerDrones {

    /** How the controller joins a Disco. */
    enum class Security { NONE, PASSWORD, SAVED_PASSWORD }

    /** One Disco in the controller's range. */
    data class Entry(
        val uid: String,
        val name: String,
        val rssi: Int,
        val known: Boolean,
        val security: Security,
    )

    /** The one connected first, then the known ones, then by signal. */
    fun sorted(entries: List<Entry>, connectedName: String?): List<Entry> =
        entries.sortedWith(
            compareByDescending<Entry> { it.name == connectedName }
                .thenByDescending { it.known }
                .thenByDescending { it.rssi }
                .thenBy { it.name },
        )

    /** A word for the signal from its RSSI in dBm. */
    fun signal(rssi: Int): String = when {
        rssi >= -60 -> "strong"
        rssi >= -75 -> "fair"
        else -> "weak"
    }

    /** The button text of a Disco: name, serial, state, signal, security. */
    fun label(e: Entry, connectedName: String?): String {
        val state = when {
            e.name == connectedName -> "connected"
            e.known -> "known"
            else -> "new"
        }
        val security = when (e.security) {
            Security.NONE -> ""
            Security.PASSWORD -> ", needs its password"
            Security.SAVED_PASSWORD -> ", password saved"
        }
        return "${e.name}\n${e.uid}: $state, ${signal(e.rssi)} signal (${e.rssi} dBm)$security"
    }

    /** True when connecting needs the pilot to type the Disco's password. */
    fun needsPassword(e: Entry): Boolean = e.security == Security.PASSWORD
}
