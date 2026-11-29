package org.yuan.axionOptimize

import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.event.server.PluginEnableEvent

internal class LoaderRetention : Listener {
    private data class Entry(val name: String, val loader: WeakReference<ClassLoader>, val disabled: Long)
    private val entries = ArrayDeque<Entry>(64)

    @EventHandler(priority = EventPriority.MONITOR)
    fun disabled(event: PluginDisableEvent) {
        synchronized(entries) {
            if (entries.size == 64) entries.removeFirst()
            entries.addLast(Entry(event.plugin.name, WeakReference(event.plugin.javaClass.classLoader), System.nanoTime()))
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun enabled(event: PluginEnableEvent) {
        synchronized(entries) { entries.removeAll { it.loader.get() === event.plugin.javaClass.classLoader } }
    }

    fun threads(): List<Pair<String, String>> {
        val now = System.nanoTime()
        val candidates = synchronized(entries) {
            entries.removeAll { it.loader.get() == null }
            entries.filter { now - it.disabled >= TimeUnit.SECONDS.toNanos(30) }
        }
        if (candidates.isEmpty()) return emptyList()
        var group = Thread.currentThread().threadGroup
        while (group.parent != null) group = group.parent
        val threads = arrayOfNulls<Thread>(minOf(4096, group.activeCount().coerceAtLeast(16) * 2))
        val count = group.enumerate(threads, true)
        val findings = mutableListOf<Pair<String, String>>()
        for (index in 0 until count) {
            val thread = threads[index] ?: continue
            val loader = thread.contextClassLoader ?: continue
            val owner = candidates.firstOrNull { it.loader.get() === loader } ?: continue
            if (thread.isAlive) findings.add(owner.name to thread.name.take(120))
            if (findings.size == 8) break
        }
        return findings
    }
}

