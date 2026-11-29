package org.yuan.axionOptimize

import com.sun.management.GarbageCollectorMXBean
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType

internal class HeapTrend {
    private val collectors = ManagementFactory.getGarbageCollectorMXBeans().filterIsInstance<GarbageCollectorMXBean>()
    private val heapPools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }.map { it.name }
    private var lastEnd = -1L
    private val samples = ArrayDeque<Long>(8)
    @Volatile var retained: Pair<Int, Long>? = null
        private set

    fun sample() {
        val event = collectors.mapNotNull { it.lastGcInfo }.maxByOrNull { it.endTime } ?: return
        if (event.endTime <= lastEnd) return
        lastEnd = event.endTime
        val usage = event.memoryUsageAfterGc
        if (!heapPools.all { it in usage }) return
        if (samples.size == 8) samples.removeFirst()
        samples.addLast(heapPools.sumOf { usage.getValue(it).used })
        retained = samples.size to (samples.last() - samples.first())
    }
}

