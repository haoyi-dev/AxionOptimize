package org.yuan.axionOptimize

import java.lang.management.ManagementFactory
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal class SessionProfiler(private val mainId: Long, private val mainClasses: Map<String, String>) : AutoCloseable {
    private val threads = ManagementFactory.getThreadMXBean()
    private val worker = Executors.newSingleThreadScheduledExecutor { job ->
        Thread(job, "AxionOptimize-profiler").apply { isDaemon = true }
    }
    private val samples = arrayOfNulls<StackTraceElement>(240)
    private val owners = arrayOfNulls<String>(samples.size)
    private val causes = arrayOfNulls<String>(samples.size)
    private var cursor = 0
    @Volatile var stride = 1
    private var cycle = 0
    val heap = HeapTrend()
    @Volatile var linux: LinuxMetrics? = null
        private set
    @Volatile var deadlocks: Int? = null
        private set
    @Volatile var mainCpu: Double? = null
        private set
    private var cpuNanos = -1L
    private var wallNanos = 0L
    @Volatile var failed = false
        private set

    fun start() {
        worker.scheduleWithFixedDelay({
            if (++cycle % stride == 0) {
                try {
                    if (cycle % 40 == 0) {
                        heap.sample()
                        if (threads.isThreadCpuTimeSupported && threads.isThreadCpuTimeEnabled) {
                            val now = System.nanoTime()
                            val cpu = threads.getThreadCpuTime(mainId)
                            if (cpuNanos >= 0 && cpu >= cpuNanos && now > wallNanos)
                                mainCpu = (100.0 * (cpu - cpuNanos) / (now - wallNanos)).coerceIn(0.0, 100.0)
                            wallNanos = now
                            cpuNanos = cpu
                        }
                        deadlocks = if (threads.isSynchronizerUsageSupported)
                            threads.findDeadlockedThreads()?.size ?: 0 else threads.findMonitorDeadlockedThreads()?.size ?: 0
                    }
                    if (cycle == 1 || cycle % 240 == 0) linux = LinuxMetrics.read()
                    val info = threads.getThreadInfo(mainId, 24)
                    val stack = info?.stackTrace.orEmpty()
                    val owner = stack.firstNotNullOfOrNull { mainClasses[it.className] }
                    val cause = when {
                        info?.threadState == Thread.State.BLOCKED -> "lock"
                        stack.any { it.className == "java.util.concurrent.CompletableFuture" && it.methodName in setOf("join", "get", "waitingGet") } -> "future"
                        stack.any { it.className.startsWith("java.sql.") || it.className.startsWith("com.mysql.") || it.className.startsWith("org.postgresql.") } -> "sql"
                        stack.any { it.className.startsWith("jdk.internal.net.http.") } -> "http"
                        stack.any { it.className.startsWith("sun.nio.fs.") || it.className == "java.io.FileInputStream" } -> "disk"
                        else -> null
                    }
                    synchronized(samples) {
                        samples[cursor] = stack.firstOrNull()
                        owners[cursor] = owner
                        causes[cursor] = cause
                        cursor = (cursor + 1) % samples.size
                    }
                } catch (failure: SecurityException) {
                    failed = true
                    worker.shutdown()
                }
            }
        }, 0, 250, TimeUnit.MILLISECONDS)
    }

    fun hotspots(): List<Pair<StackTraceElement, Int>> =
        synchronized(samples) { samples.filterNotNull() }.groupingBy { it }.eachCount()
            .toList().sortedByDescending { it.second }.take(5)

    fun owners() = synchronized(samples) { owners.filterNotNull() }.groupingBy { it }.eachCount()
        .toList().sortedByDescending { it.second }.take(5)

    fun cause() = synchronized(samples) { causes.filterNotNull() }.groupingBy { it }.eachCount().maxByOrNull { it.value }

    override fun close() {
        worker.shutdownNow()
    }
}

