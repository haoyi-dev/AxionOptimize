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
                           val simulation: Boolean = false, val network: Boolean = false) {
    // val strategy get() = if (world == null) "AO-SAMPLE" else if (simulation) "SIMULATION" else "VIEW"
    val strategy get() = if (network) "NMS-VARLONG" else if (world == null) "AO-SAMPLE" else if (simulation) "SIMULATION" else "VIEW"
    fun comparable(workload: Load): Boolean {
        // Khi thu hẹp tầm nhìn, chính AO có thể làm giảm số Chunk được giữ tải.
        val adjusted = if (world != null && !simulation && workload.chunks < load.chunks)
            workload.copy(chunks = load.chunks) else workload
        return load.comparable(adjusted)
    }
    // fun improved(after: TickStats, workload: Load) = load.comparable(workload) &&
    fun improved(after: TickStats, workload: Load) = comparable(workload) &&
        after.p95 <= stats.p95 * 0.95 && after.mean <= stats.mean && after.p99 <= stats.p99 * 1.02
}
internal data class Decision(val time: Instant, val change: Change, val after: TickStats?, val result: String,
                             val beforeRate: Double? = null, val afterRate: Double? = null)

internal class AdaptiveSession(private val plugin: AxionOptimize, val windowSize: Int,
                               private val allowDistance: Boolean, private val floor: Int,
                               private val trigger: Double, private val automatic: Boolean,
                               private val allowSimulation: Boolean, private val simulationFloor: Int) : Listener {
    private val server: Server = plugin.server
    private val network = if (plugin.config.getBoolean("optimization.experimental-varlong"))
        VarLongAdapter.resolve(server.minecraftVersion, server.javaClass.classLoader) else null
    val profiler = SessionProfiler(Thread.currentThread().threadId(), server.pluginManager.plugins
        .associate { it.javaClass.name to it.name })
    private val window = TickWindow(windowSize)
    private val pressure = TickPressure()
    private var fastTrial: TickWindow? = null
    private var trialRate = Double.NaN
    private var afterRate = Double.NaN
    private var trialStarted = 0L
    private var restTicks = 0
    private var failedTick = false
    val chunks = ChunkActivity()
    private val entityPatches = mutableListOf<VarLongAdapter>()
    var effectPatches = 0
        private set
    var spawnPatch = false
        private set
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
        if (plugin.config.getBoolean("optimization.entity-agent", false)) {
            val targets = listOf("net.minecraft.network.protocol.game.ClientboundAddEntityPacket",
                "net.minecraft.world.effect.RegenerationMobEffect", "net.minecraft.world.effect.PoisonMobEffect",
                "net.minecraft.world.effect.WitherMobEffect")
            for ((index, name) in targets.withIndex()) {
                val adapter = VarLongAdapter.resolve(server.minecraftVersion, server.javaClass.classLoader, name) ?: continue
                if (adapter.apply()) {
                    entityPatches.add(adapter)
                    if (index == 0) spawnPatch = true else effectPatches++
                }
            }
        }
    }

    @EventHandler
    fun endTick(event: ServerTickEndEvent) {
        if (failedTick) return
        try {
            sample(event)
        } catch (failure: RuntimeException) {
            disableTick(failure)
        } catch (failure: LinkageError) {
            disableTick(failure)
        }
    }

    private fun disableTick(failure: Throwable) {
        failedTick = true
        plugin.messages.send(server.consoleSender, "tick-failed", mapOf("error" to failure.javaClass.simpleName))
        server.scheduler.runTask(plugin, Runnable { plugin.stopIfCurrent(this) })
    }

    private fun sample(event: ServerTickEndEvent) {
        window.add(event.tickDuration)
        // chunks.inspect(server, event.timeRemaining)
        if (event.tickDuration < 35.0 && elapsed % 8 == 0) chunks.inspect(server, event.timeRemaining)
        if (restTicks > 0) restTicks--
        val now = System.nanoTime()
        val targetRate = server.serverTickManager.tickRate.toDouble()
        val severe = pressure.sample(event.tickDuration, now, targetRate)
        if (pressure.healthyTicks >= 600) failures = 0
        if (automatic && severe != null && pending == null && cooldown == 0 && restTicks == 0 &&
            optimize(severe)) return
        if (pressure.healthyTicks >= 600 && restTicks == 0 && pending == null && committed.lastOrNull()?.world != null) {
            rollback()
            restTicks = 600
        }
        val trial = pending
        fastTrial?.add(event.tickDuration)
        // if (trial != null && elapsed % 40 == 0 && !trial.load.comparable(load())) comparableWindow = false
        if (trial != null && elapsed % 40 == 0 && !trial.comparable(load())) comparableWindow = false
        // if (++elapsed < windowSize) return
        if (++elapsed < (if (fastTrial != null) 160 else windowSize)) return
        elapsed = 0
        // val current = window.snapshot() ?: return
        val fast = fastTrial != null
        val current = (fastTrial ?: window).snapshot() ?: return
        fastTrial = null
        if (pending == null && current.p95 < trigger * 0.85) {
            stableP95 = stableP95?.let { it + 0.15 * (current.p95 - it) } ?: current.p95
        }
        val threshold = stableP95?.let { (it * 1.4).coerceIn(trigger * 0.85, trigger) } ?: trigger
        hotWindows = if (current.p95 >= threshold && window.ema >= threshold * 0.8) hotWindows + 1 else 0
        last = current
        val change = pending
        if (change != null) {
            val workload = load()
            afterRate = if (fast) 160e9 / (now - trialStarted) else Double.NaN
            val gainedTps = !fast || afterRate >= minOf(targetRate * 0.98, trialRate * 1.02)
            // if (owned(change) && comparableWindow && change.improved(current, workload))
            if (gainedTps && owned(change) && comparableWindow && change.improved(current, workload)) {
                committed.add(change)
                record(change, current, "commit")
                pending = null
                cooldown = 3
                failures = 0
            } else {
                rollback()
                failures++
            }
            if (fast) {
                cooldown = 0
                restTicks = 200
            }
        } else if (cooldown > 0) cooldown-- else if (automatic) optimize()
        chunks.clearActivity()
    }

    private fun load() = Load(server.onlinePlayers.size, server.worlds.sumOf { it.chunkCount },
        server.worlds.sumOf { it.entityCount })

    fun optimize(severe: TickStats? = null): Boolean {
        // val stats = last ?: return false
        val stats = severe ?: last ?: return false
        if ((severe == null && hotWindows < 2) || cooldown > 0 || restTicks > 0 || pending != null || failures >= 3 || committed.size >= 8) return false
        val workload = load()
        // server.worlds.filter { it.playerCount > 0 && it.viewDistance > floor }.maxByOrNull { it.chunkCount }
        val world = if (allowDistance) server.worlds.filter { it.playerCount > 0 && it.viewDistance > floor &&
            (severe == null || chunks.activity(it.uid) > 0) }.maxWithOrNull(compareBy({ chunks.activity(it.uid) }, { it.playerCount })) else null
        // val change = if (world != null)
        val change = if (network?.eligible == true && severe == null) {
            Change(null, 0, 1, stats, workload, network = true)
        } else if (world != null) {
            Change(world.uid, world.viewDistance, world.viewDistance - 1, stats, workload)
        } else {
            // val simulationWorld = if (allowSimulation && server.minecraftVersion == "1.21.1")
            val simulationWorld = if (allowSimulation)
                server.worlds.filter { it.playerCount > 0 && it.simulationDistance > simulationFloor }.maxByOrNull { it.entityCount } else null
            if (simulationWorld != null) Change(simulationWorld.uid, simulationWorld.simulationDistance,
                simulationWorld.simulationDistance - 1, stats, workload, true)
            else {
                if (severe != null) return false
                if (profiler.stride != 1 || profiler.failed) return false
                Change(null, 1, 4, stats, workload)
            }
        }
        pending = change
        comparableWindow = true
        try {
            if (change.network && network?.apply() != true) {
                pending = null
                return false
            }
            // setValue(change, change.applied)
            if (!change.network) setValue(change, change.applied)
        } catch (failure: RuntimeException) {
            failures = 3
            rollback()
            return false
        }
        elapsed = 0
        if (severe != null) {
            fastTrial = TickWindow(160)
            trialRate = pressure.measuredRate
            trialStarted = System.nanoTime()
        }
        chunks.clearActivity()
        return true
    }

    private fun owned(change: Change): Boolean {
        if (change.network) return network?.active == true
        if (change.world == null) return profiler.stride == change.applied
        val world = server.getWorld(change.world) ?: return false
        return (if (change.simulation) world.simulationDistance else world.viewDistance) == change.applied
    }

    private fun setValue(change: Change, value: Int) {
        if (change.network) {
            check(value == 0 && network?.restore() == true)
            return
        }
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
        fastTrial = null
        record(change, last, if (restored) "rollback" else if (matches) "restore-failed" else "external")
        cooldown = 3
        hotWindows = 0
        return restored
    }

    private fun record(change: Change, after: TickStats?, result: String) {
        // plugin.record(Decision(Instant.now(), change, after, result))
        plugin.record(Decision(Instant.now(), change, after, result, trialRate.takeIf { afterRate.isFinite() },
            afterRate.takeIf { it.isFinite() }))
        trialRate = Double.NaN
        afterRate = Double.NaN
    }

    fun stop() {
        HandlerList.unregisterAll(this)
        HandlerList.unregisterAll(chunks)
        profiler.close()
        for (adapter in entityPatches.asReversed()) {
            if (!adapter.restore()) plugin.messages.log("entity-restore-failed")
        }
        entityPatches.clear()
        while (pending != null || committed.isNotEmpty()) rollback()
    }
}

