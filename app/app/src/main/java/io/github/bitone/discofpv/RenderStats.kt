/*
 * Disco FPV. Copyright (c) 2026, Benoit Jacquemont. BSD-3-Clause.
 */
package io.github.bitone.discofpv

/**
 * The headset view's render rates over the last period, for diagnosis in
 * the app's log: new video frames per second, GL frames per second and
 * their average time on the GL thread, HUD draws per second and their
 * average time on the main thread. Fed with the view's running counters.
 */
class RenderStats {

    private var lastMs = -1L
    private var lastVideo = 0
    private val last = LongArray(4)

    /**
     * The line for the period since the previous call, or null on the first
     * call. [videoFrames] is the view's distinct frame count (-1 without a
     * stream), [counters] its GL frames, GL nanoseconds, HUD draws and HUD
     * nanoseconds.
     */
    fun line(nowMs: Long, videoFrames: Int, counters: LongArray): String? {
        val previousMs = lastMs
        val video = if (videoFrames >= lastVideo) videoFrames - lastVideo else videoFrames.coerceAtLeast(0)
        val gl = counters[0] - last[0]
        val glNs = counters[1] - last[1]
        val hud = counters[2] - last[2]
        val hudNs = counters[3] - last[3]
        lastMs = nowMs
        lastVideo = videoFrames.coerceAtLeast(0)
        counters.copyInto(last)
        if (previousMs < 0 || nowMs <= previousMs) return null
        val seconds = (nowMs - previousMs) / 1000.0
        return "fpv: video %.1f fps, gl %.1f fps (%.1f ms), hud %.1f draws/s (%.1f ms)".format(
            java.util.Locale.ROOT,
            video / seconds, gl / seconds, averageMs(glNs, gl), hud / seconds, averageMs(hudNs, hud))
    }

    private fun averageMs(nanos: Long, count: Long): Double = if (count > 0) nanos / count / 1e6 else 0.0
}
