/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import java.io.File

/**
 * The pilot's flight plans: one QGroundControl `.plan` file each
 * ([PlanFiles]), named by the pilot, in the app's own storage; the one
 * open on the Flight plan screen is remembered. The plan kept in the
 * preferences before (one plan only) becomes the first one.
 */
class PlanLibrary(private val dir: File, private val prefs: Prefs) {

    /** Where the open plan's name is kept (SharedPreferences in the app). */
    interface Prefs {
        fun get(key: String): String?
        fun put(key: String, value: String?)
    }

    init {
        dir.mkdirs()
    }

    /** The names, alphabetically. */
    fun names(): List<String> = (dir.listFiles() ?: emptyArray())
        .filter { it.isFile && it.name.endsWith(EXT) }
        .map { it.name.removeSuffix(EXT) }
        .sortedWith(String.CASE_INSENSITIVE_ORDER)

    fun exists(name: String) = file(name).isFile

    fun load(name: String): FlightPlan {
        val f = file(name)
        if (!f.isFile) return FlightPlan()
        return PlanFiles.read(f.readText()) ?: FlightPlan()
    }

    fun save(name: String, plan: FlightPlan) {
        val f = file(name)
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(PlanFiles.write(plan))
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText())
            tmp.delete()
        }
    }

    fun delete(name: String) {
        file(name).delete()
        if (current() == name) prefs.put(KEY_CURRENT, null)
    }

    fun rename(from: String, to: String): Boolean {
        if (exists(to) || !exists(from)) return false
        val wasCurrent = current() == from
        if (!file(from).renameTo(file(to))) return false
        if (wasCurrent) prefs.put(KEY_CURRENT, to)
        return true
    }

    /** The plan open on the Flight plan screen, if it still exists. */
    fun current(): String? = prefs.get(KEY_CURRENT)?.takeIf { exists(it) }

    fun setCurrent(name: String) = prefs.put(KEY_CURRENT, name)

    /** "Plan 1", "Plan 2"...: the first free one. */
    fun newName(): String {
        var n = 1
        while (exists("Plan $n")) n++
        return "Plan $n"
    }

    /** [base] if free, else "[base] 2", "[base] 3"... */
    fun freeName(base: String): String {
        val clean = clean(base).ifEmpty { return newName() }
        if (!exists(clean)) return clean
        var n = 2
        while (exists("$clean $n")) n++
        return "$clean $n"
    }

    /**
     * The open plan, creating it when there is none: the plan from before
     * the library ([legacy]) or an empty one.
     */
    fun open(legacy: FlightPlan?): Pair<String, FlightPlan> {
        current()?.let { return it to load(it) }
        names().firstOrNull()?.let { setCurrent(it); return it to load(it) }
        val name = DEFAULT_NAME
        val plan = legacy ?: FlightPlan()
        save(name, plan)
        setCurrent(name)
        return name to plan
    }

    private fun file(name: String) = File(dir, clean(name) + EXT)

    companion object {
        const val EXT = ".plan"
        const val DEFAULT_NAME = "Plan 1"
        private const val KEY_CURRENT = "current"

        /** A file-safe name: no path separators or control characters, trimmed, at most 60 characters. */
        fun clean(name: String): String =
            name.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(60)
                .trimStart('.')
    }
}
