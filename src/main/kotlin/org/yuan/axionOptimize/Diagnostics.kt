package org.yuan.axionOptimize

import com.sun.management.OperatingSystemMXBean
import java.lang.management.BufferPoolMXBean
import java.lang.management.ManagementFactory
import java.util.Locale

internal fun decimal(value: Double) = String.format(Locale.ROOT, "%.2f", value)

internal object Diagnostics {
    private val os = ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean
    private val memory = ManagementFactory.getMemoryMXBean()
    private val threads = ManagementFactory.getThreadMXBean()
    private fun mib(bytes: Long) = if (bytes >= 0) (bytes / 1048576).toString() else "—"
    private fun percent(fraction: Double?) = fraction?.takeIf { it >= 0 }?.let { decimal(it * 100) } ?: "—"

    fun hardware() = mapOf("os" to System.getProperty("os.name"), "arch" to System.getProperty("os.arch"),
        "java" to System.getProperty("java.runtime.version"), "vendor" to System.getProperty("java.vendor"),
        "processors" to Runtime.getRuntime().availableProcessors().toString(), "cpu" to percent(os?.processCpuLoad),
        "ram" to mib(os?.totalMemorySize ?: -1), "free" to mib(os?.freeMemorySize ?: -1))

    fun memory() = mapOf("used" to mib(memory.heapMemoryUsage.used), "max" to mib(memory.heapMemoryUsage.max),
        "nonheap" to mib(memory.nonHeapMemoryUsage.used),
        "classes" to ManagementFactory.getClassLoadingMXBean().loadedClassCount.toString(),
        "direct" to mib(ManagementFactory.getPlatformMXBeans(BufferPoolMXBean::class.java)
            .firstOrNull { it.name == "direct" }?.memoryUsed ?: -1))

    fun gc() = ManagementFactory.getGarbageCollectorMXBeans().map {
        mapOf("name" to it.name, "count" to it.collectionCount.takeIf { n -> n >= 0 }?.toString().orEmpty().ifEmpty { "—" },
            "time" to it.collectionTime.takeIf { n -> n >= 0 }?.toString().orEmpty().ifEmpty { "—" })
    }

    fun threads() = mapOf("count" to threads.threadCount.toString(), "peak" to threads.peakThreadCount.toString(),
        "daemon" to threads.daemonThreadCount.toString())
}

