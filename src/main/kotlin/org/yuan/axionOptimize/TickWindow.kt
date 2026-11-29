package org.yuan.axionOptimize

import kotlin.math.ceil
import kotlin.math.sqrt

internal data class TickStats(val mean: Double, val median: Double, val p95: Double, val p99: Double,
                             val max: Double, val deviation: Double, val spikes: Int, val jitter: Double = 0.0)

internal class TickWindow(private val capacity: Int) {
    init { require(capacity >= 2) }

    private val ticks = DoubleArray(capacity)
    private var position = 0
    var size = 0
        private set
    var ema = 0.0
        private set

    fun add(duration: Double) {
        if (!duration.isFinite() || duration < 0) return
        ema = if (size == 0) duration else ema + 0.05 * (duration - ema)
        ticks[position] = duration
        position = (position + 1) % capacity
        size = minOf(capacity, size + 1)
    }

    fun snapshot(): TickStats? {
        if (size == 0) return null
        val sorted = ticks.copyOf(size)
        sorted.sort()
        val mean = sorted.average()
        var differences = 0.0
        val first = if (size == capacity) position else 0
        for (index in 1 until size) differences += kotlin.math.abs(
            ticks[(first + index) % capacity] - ticks[(first + index - 1) % capacity])
        fun percentile(fraction: Double) = sorted[ceil(size * fraction).toInt() - 1]
        return TickStats(mean, (sorted[(size - 1) / 2] + sorted[size / 2]) / 2,
            percentile(0.95), percentile(0.99), sorted.last(),
            sqrt(sorted.sumOf { (it - mean) * (it - mean) } / size), sorted.count { it > 50 },
            differences / maxOf(1, size - 1))
    }
}

