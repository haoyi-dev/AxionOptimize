package org.yuan.axionOptimize

import com.destroystokyo.paper.event.server.ServerTickEndEvent
import org.bukkit.Server
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import java.time.Instant
import java.util.UUID
import kotlin.math.abs

internal data class Load(val players: Int, val chunks: Int, val entities: Int) {
    fun comparable(other: Load) = players == other.players &&
        abs(chunks - other.chunks) <= maxOf(4, chunks / 10) &&
        abs(entities - other.entities) <= maxOf(5, entities / 10)
}

internal data class Change(val world: UUID?, val before: Int, val applied: Int, val stats: TickStats, val load: Load,
                           val simulation: Boolean = false) {
    val strategy get() = if (world == null) "AO-SAMPLE" else if (simulation) "SIMULATION" else "VIEW"
    fun improved(after: TickStats, workload: Load) = load.comparable(workload) &&
        after.p95 <= stats.p95 * 0.95 && after.mean <= stats.mean && after.p99 <= stats.p99 * 1.02
}
internal data class Decision(val time: Instant, val change: Change, val after: TickStats?, val result: String)

internal class AdaptiveSession(private val plugin: AxionOptimize, val windowSize: Int,
                               private val allowDistance: Boolean, private val floor: Int,
                               private val trigger: Double, private val automatic: Boolean,
                               private val allowSimulation: Boolean, private val simulationFloor: Int) : Listener {
    private val server: Server = plugin.server
    val profiler = SessionProfiler(Thread.currentThread().threadId(), server.pluginManager.plugins
        .associate { it.javaClass.name to it.name })
    private val window = TickWindow(windowSize)
    val chunks = ChunkActivity()
    private var elapsed = 0
    private var hotWindows = 0
    private var cooldown = 0
    private var failures = 0
    private var stableP95: Double? = null
    private var pending: Change? = null
    private var comparableWindow = true
    private val committed = mutableListOf<Change>()
    var last: TickStats? = null
        private set

    fun start() {
        server.pluginManager.registerEvents(this, plugin)
        server.pluginManager.registerEvents(chunks, plugin)
        profiler.start()
    }

    @EventHandler
    fun endTick(event: ServerTickEndEvent) {
        window.add(event.tickDuration)
        chunks.inspect(server, event.timeRemaining)
        val trial = pending
        if (trial != null && elapsed % 40 == 0 && !trial.load.comparable(load())) comparableWindow = false
        if (++elapsed < windowSize) return
        elapsed = 0
        val current = window.snapshot() ?: return
        if (pending == null && current.p95 < trigger * 0.85) {
            stableP95 = stableP95?.let { it + 0.15 * (current.p95 - it) } ?: current.p95
        }
        val threshold = stableP95?.let { (it * 1.4).coerceIn(trigger * 0.85, trigger) } ?: trigger
        hotWindows = if (current.p95 >= threshold && window.ema >= threshold * 0.8) hotWindows + 1 else 0
        last = current
        val change = pending
        if (change != null) {
            val workload = load()
            if (owned(change) && comparableWindow && change.improved(current, workload)) {
                committed.add(change)
                record(change, current, "commit")
                pending = null
                cooldown = 3
                failures = 0
            } else {
                rollback()
                failures++
            }
        } else if (cooldown > 0) cooldown-- else if (automatic) optimize()
    }

    private fun load() = Load(server.onlinePlayers.size, server.worlds.sumOf { it.chunkCount },
        server.worlds.sumOf { it.entityCount })

    fun optimize(): Boolean {
        val stats = last ?: return false
        if (hotWindows < 2 || cooldown > 0 || pending != null || failures >= 3 || committed.size >= 8) return false
        val workload = load()
        val world = if (allowDistance && server.minecraftVersion == "1.21.1")
            server.worlds.filter { it.playerCount > 0 && it.viewDistance > floor }.maxByOrNull { it.chunkCount } else null
        val change = if (world != null) {
            Change(world.uid, world.viewDistance, world.viewDistance - 1, stats, workload)
        } else {
            val simulationWorld = if (allowSimulation && server.minecraftVersion == "1.21.1")
                server.worlds.filter { it.playerCount > 0 && it.simulationDistance > simulationFloor }.maxByOrNull { it.entityCount } else null
            if (simulationWorld != null) Change(simulationWorld.uid, simulationWorld.simulationDistance,
                simulationWorld.simulationDistance - 1, stats, workload, true)
            else {
                if (profiler.stride != 1 || profiler.failed) return false
                Change(null, 1, 4, stats, workload)
            }
        }
        pending = change
        comparableWindow = true
        try {
            setValue(change, change.applied)
        } catch (failure: RuntimeException) {
            failures = 3
            rollback()
            return false
        }
        elapsed = 0
        return true
    }

    private fun owned(change: Change): Boolean {
        if (change.world == null) return profiler.stride == change.applied
        val world = server.getWorld(change.world) ?: return false
        return (if (change.simulation) world.simulationDistance else world.viewDistance) == change.applied
    }

    private fun setValue(change: Change, value: Int) {
        if (change.world == null) { profiler.stride = value; return }
        val world = server.getWorld(change.world) ?: return
        if (change.simulation) world.simulationDistance = value else world.viewDistance = value
    }

    fun rollback(): Boolean {
        val change = pending ?: committed.lastOrNull() ?: return false
        val matches = owned(change)
        val restored = try {
            if (matches) setValue(change, change.before)
            matches
        } catch (failure: RuntimeException) {
            failures = 3
            plugin.messages.log("restore-failed")
            false
        }
        if (pending != null) pending = null else committed.removeLast()
        record(change, last, if (restored) "rollback" else if (matches) "restore-failed" else "external")
        cooldown = 3
        hotWindows = 0
        return restored
    }

    private fun record(change: Change, after: TickStats?, result: String) {
        plugin.record(Decision(Instant.now(), change, after, result))
    }

    fun stop() {
        HandlerList.unregisterAll(this)
        HandlerList.unregisterAll(chunks)
        profiler.close()
        while (pending != null || committed.isNotEmpty()) rollback()
    }
}

