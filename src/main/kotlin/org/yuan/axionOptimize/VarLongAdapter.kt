package org.yuan.axionOptimize

import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType

internal class VarLongAdapter private constructor(private val target: Class<*>, private val install: MethodHandle,
                                                private val revert: MethodHandle) {
    var active = false
        private set
    var eligible = true
        private set

    fun apply(): Boolean {
        if (!eligible || active) return false
        eligible = false
        active = try { install.invoke("1.21.1", target) as Boolean }
            catch (failure: java.lang.instrument.UnmodifiableClassException) { false }
            catch (failure: LinkageError) { false }
            catch (failure: UnsupportedOperationException) { false }
        return active
    }

    fun restore(): Boolean {
        if (!active) return false
        val restored = try { revert.invoke(target) as Boolean }
            catch (failure: java.lang.instrument.UnmodifiableClassException) { false }
            catch (failure: LinkageError) { false }
            catch (failure: UnsupportedOperationException) { false }
        if (!restored) return false
        active = false
        return true
    }

    companion object {
        fun resolve(version: String, serverLoader: ClassLoader, targetName: String = "net.minecraft.network.VarLong"): VarLongAdapter? {
            if (version != "1.21.1") return null
            return try {
                val agent = Class.forName("org.yuan.axionOptimize.agent.OptimizationAgent", false, ClassLoader.getSystemClassLoader())
                // val target = Class.forName("net.minecraft.network.VarLong", false, serverLoader)
                val target = Class.forName(targetName, false, serverLoader)
                val lookup = MethodHandles.publicLookup()
                // VarLong dùng lookup public, các ef được agent check trong bytecode
                if (targetName == "net.minecraft.network.VarLong")
                    lookup.findStatic(target, "getByteSize", MethodType.methodType(Int::class.javaPrimitiveType, Long::class.javaPrimitiveType))
                val install = lookup.findStatic(agent, "install", MethodType.methodType(Boolean::class.javaPrimitiveType, String::class.java, Class::class.java))
                val revert = lookup.findStatic(agent, "rollback", MethodType.methodType(Boolean::class.javaPrimitiveType, Class::class.java))
                VarLongAdapter(target, install, revert)
            } catch (failure: ReflectiveOperationException) { null }
              catch (failure: LinkageError) { null }
              catch (failure: SecurityException) { null }
        }
    }

