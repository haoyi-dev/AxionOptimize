package org.yuan.axionOptimize

import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.ChunkUnloadEvent
import org.bukkit.event.entity.CreatureSpawnEvent
import org.bukkit.event.EventPriority
import java.util.UUID
import org.bukkit.Server
import org.bukkit.Location

internal data class Sector(val world: UUID, val x: Int, val z: Int)

internal class ChunkActivity : Listener {
    var loaded = 0L
        private set
    var generated = 0L
        private set
    var unloaded = 0L
        private set
    private val births = LinkedHashMap<Sector, Int>(128, 0.75f, true)
    private val spawnPosition = Location(null, 0.0, 0.0, 0.0)
    private var lastSector: Sector? = null
    private var consecutive = 0
    private val inspections = InspectionQueue(128)
    private val loads = HashMap<UUID, Int>()

    fun activity(world: UUID) = loads[world] ?: 0
    fun clearActivity() = loads.clear()
    var inspected = 0L
        private set
    var forced = 0L
        private set
    var ticketed = 0L
        private set

    @EventHandler fun load(event: ChunkLoadEvent) {
        loaded++
        loads.merge(event.world.uid, if (event.isNewChunk) 3 else 1, Int::plus)
        if (event.isNewChunk) generated++
        // if (inspections.size < 128) inspections.offer(Sector(event.world.uid, event.chunk.x, event.chunk.z), event.isNewChunk)
        if (loaded % 32 == 0L && inspections.size < 128) inspections.offer(Sector(event.world.uid, event.chunk.x, event.chunk.z), event.isNewChunk)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun unload(event: ChunkUnloadEvent) { unloaded++ }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun spawn(event: CreatureSpawnEvent) {
        // val location = event.location
        // val key = Sector(event.entity.world.uid, location.blockX shr 4, location.blockZ shr 4)
        // births[key] = (births[key] ?: 0) + 1
        val location = event.entity.getLocation(spawnPosition) ?: return
        val x = location.blockX shr 4
        val z = location.blockZ shr 4
        val world = event.entity.world.uid
        location.world = null
        val previous = lastSector
        if (previous != null && previous.world == world && previous.x == x && previous.z == z) {
            consecutive++
            return
        }
        flushBirths()
        lastSector = Sector(world, x, z)
        consecutive = 1
    }

    private fun flushBirths() {
        val key = lastSector ?: return
        if (consecutive == 0) return
        births[key] = (births[key] ?: 0) + consecutive
        consecutive = 0
        if (births.size > 128) births.remove(births.keys.first())
    }

    // fun busiest() = births.maxByOrNull { it.value }
    fun busiest(): Map.Entry<Sector, Int>? {
        flushBirths()
        return births.maxByOrNull { it.value }
    }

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

