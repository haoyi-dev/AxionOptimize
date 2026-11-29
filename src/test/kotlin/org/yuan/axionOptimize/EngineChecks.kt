package org.yuan.axionOptimize

internal object EngineChecks {
    fun window() {
        val ticks = TickWindow(100)
        check(ticks.snapshot() == null)
        ticks.add(Double.NaN)
        ticks.add(-1.0)
        check(ticks.size == 0)
        for (i in 1..100) ticks.add(i.toDouble())
        val stats = requireNotNull(ticks.snapshot())
        check(stats.mean == 50.5 && stats.median == 50.5 && stats.p95 == 95.0 && stats.p99 == 99.0)
        check(stats.spikes == 50 && stats.max == 100.0 && stats.jitter == 1.0)
        ticks.add(101.0)
        check(ticks.snapshot()?.mean == 51.5 && ticks.size == 100)
    }

    fun smoothing() {
        val ticks = TickWindow(2)
        ticks.add(10.0)
        ticks.add(30.0)
        check(ticks.ema == 11.0)
    }

    fun workload() {
        val load = Load(12, 500, 100)
        check(load.comparable(load.copy(chunks = 520)))
        check(!load.comparable(load.copy(players = 11)))
        check(!load.comparable(load.copy(entities = 160)))
    }

    fun storage() {
        val dir = java.nio.file.Files.createTempDirectory("ao-check")
        val file = dir.resolve("history.txt")
        try {
            HistoryStore(file).use { store -> repeat(130) { store.append(it.toString()) } }
            val saved = java.nio.file.Files.readAllLines(file)
            check(saved.size == 100 && saved.first() == "30" && saved.last() == "129")
            HistoryStore(file).use { store -> store.append("130") }
            check(java.nio.file.Files.readAllLines(file).last() == "130")
        } finally {
            java.nio.file.Files.deleteIfExists(file)
            java.nio.file.Files.deleteIfExists(dir)
        }
    }

    fun regression() {
        val baseline = TickStats(45.0, 43.0, 52.0, 65.0, 70.0, 4.0, 12)
        val load = Load(20, 500, 350)
        val change = Change(null, 1, 4, baseline, load)
        val better = baseline.copy(mean = 43.0, p95 = 48.0)
        check(change.improved(better, load))
        check(!change.improved(better.copy(p99 = 75.0), load))
        check(!change.improved(better, load.copy(players = 19)))
        check(!change.improved(baseline, load))
    }

    fun flightRecording() {
        val file = java.nio.file.Files.createTempFile("ao-test", ".jfr")
        try {
            jdk.jfr.Recording().use { recording ->
                recording.enable("org.yuan.AxionOptimization")
                recording.start()
                val stats = TickStats(10.0, 10.0, 12.0, 15.0, 16.0, 1.0, 0)
                OptimizationEvent().publish(Decision(java.time.Instant.now(), Change(null, 1, 4, stats, Load(1, 1, 1)), stats, "rollback"))
                recording.stop()
                recording.dump(file)
            }
            val recorded = jdk.jfr.consumer.RecordingFile.readAllEvents(file).single { it.eventType.name == "org.yuan.AxionOptimization" }
            check(recorded.getDouble("baselineP95") == 12.0 && recorded.getString("outcome") == "rollback")
        } finally { java.nio.file.Files.deleteIfExists(file) }
    }

    fun queue() {
        val id = java.util.UUID.randomUUID()
        val keys = (0..6).map { Sector(id, it, 0) }
        val queue = InspectionQueue(5)
        queue.offer(keys[0], false)
        keys.forEach { queue.offer(it, true) }
        check(queue.size == 5)
        check(List(5) { queue.poll() } == listOf(keys[1], keys[2], keys[3], keys[0], keys[4]))
        check(queue.poll() == null)
    }

    fun profilerShutdown() {
        val profiler = SessionProfiler(Thread.currentThread().threadId(), emptyMap())
        profiler.start()
        profiler.close()
        val deadline = System.nanoTime() + 2_000_000_000
        while (Thread.getAllStackTraces().keys.any { it.name == "AxionOptimize-profiler" } && System.nanoTime() < deadline)
            Thread.sleep(10)
        check(Thread.getAllStackTraces().keys.none { it.name == "AxionOptimize-profiler" })
    }

    @JvmStatic fun main(args: Array<String>) {
        window()
        smoothing()
        workload()
        storage()
        profilerShutdown()
        regression()
        flightRecording()
        queue()
    }
}

