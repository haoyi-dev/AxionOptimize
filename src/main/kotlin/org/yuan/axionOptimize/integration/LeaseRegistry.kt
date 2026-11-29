package org.yuan.axionOptimize.integration

import java.util.IdentityHashMap
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.plugin.Plugin

internal class LeaseRegistry(private val report: (String, Int, Int) -> Unit) : ResourceLeases, Listener {
    private val leases = IdentityHashMap<Plugin, IdentityHashMap<AutoCloseable, Boolean>>()
    private var count = 0
    private var closed = false
    private var closing: Plugin? = null

    fun start() { closed = false }

    override fun register(owner: Plugin, resource: AutoCloseable): Boolean {
        check(Bukkit.isPrimaryThread())
        if (closed || owner === closing || !owner.isEnabled || Bukkit.getPluginManager().getPlugin(owner.name) !== owner || count >= 512) return false
        if (leases.values.any { it.containsKey(resource) }) return false
        val entries = leases.getOrPut(owner) { IdentityHashMap() }
        if (entries.size >= 64) return false
        entries[resource] = true
        count++
        return true
    }

    override fun release(owner: Plugin, resource: AutoCloseable): Boolean {
        check(Bukkit.isPrimaryThread())
        val entries = leases[owner] ?: return false
        if (entries.remove(resource) == null) return false
        count--
        if (entries.isEmpty()) leases.remove(owner)
        return true
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun disabled(event: PluginDisableEvent) = cleanup(event.plugin)

    private fun cleanup(owner: Plugin) {
        val entries = leases.remove(owner) ?: return
        count -= entries.size
        var failures = 0
        val previous = closing
        closing = owner
        try {
            for (resource in entries.keys) {
                try { resource.close() }
                catch (failure: Exception) { failures++ }
            }
        } finally {
            closing = previous
        }
        report(owner.name, entries.size - failures, failures)
    }

    fun shutdown() {
        closed = true
        for (owner in leases.keys.toList()) cleanup(owner)
    }
}

