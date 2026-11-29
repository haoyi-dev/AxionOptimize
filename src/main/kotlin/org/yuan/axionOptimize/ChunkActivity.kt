package org.yuan.axionOptimize

import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.bukkit.event.entity.CreatureSpawnEvent
import org.bukkit.event.EventPriority
import java.util.UUID
import org.bukkit.Server

internal data class Sector(val world: UUID, val x: Int, val z: Int)

internal class ChunkActivity : Listener {
    var loaded = 0L
        private set
    var generated = 0L
        private set
    var unloaded = 0L
        private set
    private val births = LinkedHashMap<Sector, Int>(128, 0.75f, true)
    private val inspections = InspectionQueue(128)
    var inspected = 0L
        private set
    var forced = 0L
        private set
    var ticketed = 0L
        private set

    @EventHandler fun load(event: ChunkLoadEvent) {
        loaded++
        if (event.isNewChunk) generated++
        if (inspections.size < 128) inspections.offer(Sector(event.world.uid, event.chunk.x, event.chunk.z), event.isNewChunk)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun unload(event: ChunkUnloadEvent) { unloaded++ }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun spawn(event: CreatureSpawnEvent) {
        val location = event.location
        val key = Sector(event.entity.world.uid, location.blockX shr 4, location.blockZ shr 4)
        births[key] = (births[key] ?: 0) + 1
        if (births.size > 128) births.remove(births.keys.first())
    }

    fun busiest() = births.maxByOrNull { it.value }

    fun inspect(server: Server, remainingNanos: Long) {
        if (inspections.size == 0 || remainingNanos < 2_000_000) return
        val budget = minOf(150_000L, remainingNanos / 100)
        val start = System.nanoTime()
        repeat(4) {
            if (System.nanoTime() - start >= budget) return
            val key = inspections.poll() ?: return
            val world = server.getWorld(key.world) ?: return@repeat
            if (!world.isChunkLoaded(key.x, key.z)) return@repeat
            val chunk = world.getChunkAt(key.x, key.z)
            inspected++
            if (chunk.isForceLoaded) forced++
            if (chunk.pluginChunkTickets.isNotEmpty()) ticketed++
        }
    }
}

