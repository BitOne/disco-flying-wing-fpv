/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

/** How the main screen names a device. Unit-tested. */
object DeviceLabels {
    /**
     * The device's [name], with the end of its serial number ([uid]) when
     * another device in [names] has the same name: the phone keeps every
     * Disco it has seen, and two of them can share a name.
     */
    fun label(name: String, uid: String, names: List<String>): String =
        if (names.count { it == name } > 1) "$name (serial ...${uid.takeLast(6)})" else name
}
