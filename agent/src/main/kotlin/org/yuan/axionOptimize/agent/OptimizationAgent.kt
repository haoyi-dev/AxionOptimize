package org.yuan.axionOptimize.agent

import java.lang.instrument.ClassFileTransformer
import java.lang.instrument.Instrumentation
import java.security.ProtectionDomain

object OptimizationAgent {
    @Volatile private var runtime: Instrumentation? = null
    // Cũ: private var active: Trial? = null
    // Mỗi lớp có vòng đời hoàn tác riêng.
    private val active = mutableMapOf<Class<*>, Trial>()

    @JvmStatic fun premain(options: String?, instrumentation: Instrumentation) = attach(instrumentation)
    @JvmStatic fun agentmain(options: String?, instrumentation: Instrumentation) = attach(instrumentation)

    @Synchronized private fun attach(instrumentation: Instrumentation) {
        runtime = instrumentation
    }

    private class Trial(val target: Class<*>) : ClassFileTransformer {
        @Volatile var original: ByteArray? = null
        @Volatile var applied = false
        @Volatile var reverting = false

        override fun transform(loader: ClassLoader?, name: String?, type: Class<*>?, domain: ProtectionDomain?, bytes: ByteArray): ByteArray? {
            // Cũ: name != VarLongPatch.owner
            if (type !== target || loader !== target.classLoader || name != target.name.replace('.', '/')) return null
            applied = false
            if (reverting) return null
            // Cũ: val rewritten = VarLongPatch.rewrite(bytes) ?: return null
            val rewritten = (if (name == VarLongPatch.owner) VarLongPatch.rewrite(bytes) else EntityPatch.rewrite(bytes)) ?: return null
            original = bytes.copyOf()
            applied = true
            return rewritten
        }
    }

    @JvmStatic @Synchronized fun install(version: String, type: Class<*>): Boolean {
        val jvm = runtime ?: return false
        val name = type.name.replace('.', '/')
        if (version != "1.21.1" || (name != VarLongPatch.owner && name != EntityPatch.spawn && name !in EntityPatch.intervals) ||
            !jvm.isRetransformClassesSupported || !jvm.isModifiableClass(type) || type in active) return false
        val trial = Trial(type)
        jvm.addTransformer(trial, true)
        try {
            jvm.retransformClasses(type)
            if (!trial.applied) return false
            active[type] = trial
            return true
        } finally {
            if (active[type] !== trial) jvm.removeTransformer(trial)
        }
    }

    @JvmStatic @Synchronized fun rollback(type: Class<*>): Boolean {
        val trial = active[type] ?: return false
        val jvm = runtime ?: return false
        if (type !== trial.target || trial.original == null) return false
        trial.reverting = true
        try {
            // JVM dựng lại bytecode với các transformer còn lại theo đúng thứ tự.
            jvm.retransformClasses(type)
        } finally {
            trial.reverting = false
        }
        if (trial.applied) return false
        jvm.removeTransformer(trial)
        trial.original = null
        active.remove(type)
        return true
    }
}

