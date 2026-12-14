/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

/**
 * The kinds of lines the diagnosis log can keep (Settings, Diagnosis), each
 * with the log tags it covers. [SYSTEM] is every other tag at info level.
 */
enum class LogKind(val tags: List<String>, val level: String) {
    COMMANDS(listOf(CommandLog.TAG), "D"),
    FRAME_RATE(listOf("Headset"), "I"),
    APP(listOf("Main", "DroneScreen", "DiscoFpv", "HudButton", "TileLayer", "MapsforgeTiles"), "I"),
    SYSTEM(emptyList(), "I");

    companion object {
        /**
         * The logcat filter for [kinds]: each kind's tags at its level, the
         * other kinds' tags silenced, and every other tag at info level only
         * with [SYSTEM]. Empty when nothing is to be logged. Unit-tested.
         */
        fun filter(kinds: Set<LogKind>): List<String> {
            if (kinds.isEmpty()) return emptyList()
            val specs = entries.filter { it != SYSTEM }.flatMap { k ->
                k.tags.map { tag -> "$tag:" + if (k in kinds) k.level else "S" }
            }
            return specs + if (SYSTEM in kinds) "*:I" else "*:S"
        }
    }
}
