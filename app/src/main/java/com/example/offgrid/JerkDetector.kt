package com.example.offgrid

import kotlin.math.sqrt

/**
 * Detects a sharp change in acceleration (jerk), not constant acceleration or speed.
 * Acceleration is in m/s² and timestamps are monotonic sensor nanoseconds.
 */
internal class JerkDetector(
    private val minimumDelta: Double = 8.0,
    private val minimumJerk: Double = 140.0
) {
    private data class Sample(val x: Float, val y: Float, val z: Float, val nanos: Long)

    private var previous: Sample? = null

    fun reset() {
        previous = null
    }

    /** The first sample is a baseline; stale or invalid intervals cannot trigger a lock. */
    fun addSample(x: Float, y: Float, z: Float, timestampNanos: Long): Boolean {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || timestampNanos < 0) {
            reset()
            return false
        }

        val last = previous
        if (last != null && timestampNanos <= last.nanos) return false
        previous = Sample(x, y, z, timestampNanos)
        if (last == null) return false

        val elapsed = timestampNanos - last.nanos
        // Ignore duplicate/noisy samples and discontinuities after a sensor pause.
        if (elapsed < 5_000_000L || elapsed > 200_000_000L) return false

        val dx = x.toDouble() - last.x
        val dy = y.toDouble() - last.y
        val dz = z.toDouble() - last.z
        val delta = sqrt(dx * dx + dy * dy + dz * dz)
        val jerk = delta / (elapsed / 1_000_000_000.0)
        return delta >= minimumDelta && jerk >= minimumJerk
    }
}
