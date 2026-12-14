/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * Vibrates the phone and beeps for the way home's warnings
 * ([HudAlerts.WAY_HOME]): at once when one appears, then every
 * [WarningAlarmCore.REPEAT_MS] while one stays. In the headset a line of
 * text is easy to miss.
 */
class WarningAlarm(context: Context) {

    private val core = WarningAlarmCore()
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, VOLUME) }.getOrNull()

    /** The HUD's current warnings; sounds when [WarningAlarmCore] says so. */
    fun update(alerts: List<String>, nowMs: Long) {
        if (!core.shouldSound(alerts.filter { it in HudAlerts.WAY_HOME }.toSet(), nowMs)) return
        runCatching { vibrator?.vibrate(VibrationEffect.createWaveform(PATTERN, -1)) }
        runCatching { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, TONE_MS) }
    }

    fun release() {
        tone?.release()
    }

    private companion object {
        const val VOLUME = 100
        const val TONE_MS = 600
        val PATTERN = longArrayOf(0, 300, 150, 300)
    }
}

/** When to sound (pure, unit-tested): a new warning, or a reminder while one stays. */
class WarningAlarmCore {

    private var active: Set<String> = emptySet()
    private var lastMs: Long? = null

    fun shouldSound(warnings: Set<String>, nowMs: Long): Boolean {
        val added = (warnings - active).isNotEmpty()
        active = warnings
        if (warnings.isEmpty()) {
            lastMs = null
            return false
        }
        val last = lastMs
        if (added || last == null || nowMs - last >= REPEAT_MS) {
            lastMs = nowMs
            return true
        }
        return false
    }

    companion object {
        const val REPEAT_MS = 20_000L
    }
}
