package org.yuan.axionOptimize

import jdk.jfr.Category
import jdk.jfr.Event
import jdk.jfr.Label
import jdk.jfr.Name

@Name("org.yuan.AxionOptimization")
@Label("Thay đổi tối ưu AO")
@Category("AxionOptimize")
internal class OptimizationEvent : Event() {
    @JvmField var strategy: String = ""
    @JvmField var outcome: String = ""
    @JvmField var baselineP95: Double = 0.0
    @JvmField var measuredP95: Double = Double.NaN

    fun publish(decision: Decision) {
        if (!isEnabled) return
        strategy = decision.change.strategy
        outcome = decision.result
        baselineP95 = decision.change.stats.p95
        measuredP95 = decision.after?.p95 ?: Double.NaN
        commit()
    }
}

