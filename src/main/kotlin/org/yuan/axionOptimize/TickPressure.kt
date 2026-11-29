package org.yuan.axionOptimize

internal class TickPressure {
    private val recent = TickWindow(40)
    private var ticks = 0
    private var start = 0L
    private var streak = 0
    var measuredRate = Double.NaN
        private set
    var healthyTicks = 0
        private set

    fun sample(duration: Double, now: Long, targetRate: Double): TickStats? {
        recent.add(duration)
        if (start == 0L) { start = now; return null }
        if (++ticks < 40) return null
        val span = now - start
        start = now
        ticks = 0
        val stats = recent.snapshot() ?: return null
        val budget = 1000.0 / targetRate
        measuredRate = if (span > 0) 40e9 / span else Double.NaN
        val slow = measuredRate < targetRate * 0.93
        val stressed = slow && stats.mean >= budget * 0.92 && stats.p95 >= budget
        streak = if (stressed) minOf(streak + 1, 2) else 0
        healthyTicks = if (!slow && stats.p95 < budget * 0.75) minOf(1200, healthyTicks + 40) else 0
        return if (streak == 2) stats else null
    }
}
