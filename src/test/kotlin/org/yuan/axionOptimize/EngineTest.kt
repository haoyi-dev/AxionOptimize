package org.yuan.axionOptimize

import org.junit.jupiter.api.Test

internal class EngineTest {
    @Test fun slidingWindow() = EngineChecks.window()
    @Test fun exponentialAverage() = EngineChecks.smoothing()
    @Test fun comparableWorkload() = EngineChecks.workload()
    @Test fun boundedHistory() = EngineChecks.storage()
    @Test fun workerShutdown() = EngineChecks.profilerShutdown()
    @Test fun regression() = EngineChecks.regression()
    @Test fun sustainedDrop() = EngineChecks.sustainedDrop()
    @Test fun flightRecording() = EngineChecks.flightRecording()
    @Test fun boundedQueue() = EngineChecks.queue()
    @Test fun allocationEvidence() = EngineChecks.allocationEvidence()
}

