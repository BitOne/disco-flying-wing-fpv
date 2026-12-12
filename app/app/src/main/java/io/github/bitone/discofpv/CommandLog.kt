/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.system.Os
import com.parrot.drone.sdkcore.arsdk.ArsdkCore
import com.parrot.drone.sdkcore.arsdk.command.ArsdkCommand
import java.io.File
import java.io.OutputStream

/**
 * Every ARSDK command between the app and the controller (and the Disco
 * behind it), for diagnosis (Settings). GroundSdk formats each command in
 * its native log (tag [TAG], debug level); a logcat process of the app
 * writes those lines, and the app's own at info level, to rotating files.
 */
object CommandLog {

    /** The native log tag of GroundSdk's command logger. */
    const val TAG = "arsdkcore_command"

    /** Rotated files kept after the current one. */
    const val ROTATED = 4

    /** Size of each file in KB before it rotates. */
    private const val FILE_KB = 4096

    private var process: Process? = null

    /**
     * Lets the command logger's debug lines through. Read by the native
     * logger at its first line, so called at start, before any command.
     */
    fun prepare() {
        runCatching { Os.setenv("ULOG_LEVEL_$TAG", "D", true) }
    }

    /** The current file. */
    fun file(context: Context): File = File(context.filesDir, "command-log.txt")

    /** File names of a log, oldest first: base.N down to base.1, then base. */
    fun names(base: String, rotated: Int = ROTATED): List<String> =
        (rotated downTo 1).map { "$base.$it" } + base

    /** The log's files that exist, oldest first. */
    fun files(context: Context): List<File> =
        names(file(context).path).map(::File).filter { it.exists() }

    /**
     * Starts or stops the log. GroundSdk must be running: its engine turns
     * the command log off when it starts.
     */
    @Synchronized
    fun apply(context: Context, on: Boolean) {
        ArsdkCore.setCommandLogLevel(if (on) ArsdkCommand.LOG_LEVEL_ALL else ArsdkCommand.LOG_LEVEL_NONE)
        if (on && process == null) {
            process = runCatching {
                ProcessBuilder("logcat", "-v", "threadtime", "-f", file(context).path,
                    "-r", FILE_KB.toString(), "-n", ROTATED.toString(), "*:I", "$TAG:D")
                    .redirectErrorStream(true).start()
            }.getOrNull()
        } else if (!on) {
            process?.destroy()
            process = null
        }
    }

    /** Writes the whole log, oldest first, to [out]; false if there is none. */
    fun copyTo(context: Context, out: OutputStream): Boolean {
        val all = files(context)
        all.forEach { f -> f.inputStream().use { it.copyTo(out) } }
        return all.isNotEmpty()
    }

    /** Deletes the log's files (a running log goes on in a new file). */
    fun clear(context: Context) {
        files(context).forEach { it.delete() }
    }
}
