package org.yuan.axionOptimize

import org.openjdk.jmh.annotations.Benchmark
import org.openjdk.jmh.annotations.BenchmarkMode
import org.openjdk.jmh.annotations.Fork
import org.openjdk.jmh.annotations.Measurement
import org.openjdk.jmh.annotations.Mode
import org.openjdk.jmh.annotations.OutputTimeUnit
import org.openjdk.jmh.annotations.Scope
import org.openjdk.jmh.annotations.Setup
import org.openjdk.jmh.annotations.State
import org.openjdk.jmh.annotations.Warmup
import java.util.concurrent.TimeUnit

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5)
@Measurement(iterations = 8)
@Fork(2)
open class TickBenchmark {
    private val ticks = TickWindow(600)
    private var index = 0

    @Setup
    fun fill() {
        repeat(600) { ticks.add((it % 70).toDouble()) }
    }

    @Benchmark
    fun collect(): Double {
        index = (index + 1) % 70
        ticks.add(index.toDouble())
        return ticks.ema
    }

    @Benchmark
    fun percentile() = requireNotNull(ticks.snapshot()).p95
}

