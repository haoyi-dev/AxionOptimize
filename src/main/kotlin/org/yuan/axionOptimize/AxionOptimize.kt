package org.yuan.axionOptimize

import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.nio.file.Files
import java.time.Instant
import java.util.Locale

class AxionOptimize : JavaPlugin() {
    internal lateinit var messages: MessageManager
        private set
    private val dashboard = Dashboard(this)
    private var history: HistoryStore? = null
    private var session: AdaptiveSession? = null
    private val commands = "start stop status scan optimize report profile hardware memory leaks gc threads plugins chunks entities network config rollback history gui reload debug help".split(' ')
    private val profiles = setOf("AUTO", "SAFE", "BALANCED", "PERFORMANCE", "CUSTOM")
    private var profile = "AUTO"
    private var debug = false
    private var lastDecisionLog = 0L
    private var rescueMode = false
    private var reportTask: org.bukkit.scheduler.BukkitTask? = null
    private var auditing = false
    private var readingRetention = false
    private val loaders = LoaderRetention()
    private var checkingLoaders = false
    private val leases = org.yuan.axionOptimize.integration.LeaseRegistry { owner, closed, failed ->
        messages.send(server.consoleSender, "lease-cleanup", mapOf("owner" to owner,
            "closed" to closed.toString(), "failed" to failed.toString()))
    }

    override fun onEnable() {
        saveDefaultConfig()
        history = HistoryStore(dataFolder.toPath().resolve("history.txt"))
        if (!dataFolder.resolve("messages.yml").exists()) saveResource("messages.yml", false)
        // val messages = MessageManager(this)
        messages = MessageManager(this)
        readSettings()
        leases.start()
        server.servicesManager.register(org.yuan.axionOptimize.integration.ResourceLeases::class.java,
            leases, this, org.bukkit.plugin.ServicePriority.Normal)
        server.pluginManager.registerEvents(leases, this)
        server.pluginManager.registerEvents(loaders, this)
        server.pluginManager.registerEvents(dashboard, this)
        if (config.getBoolean("general.auto-start")) start()
        messages.log("enabled")
    }

    private fun readSettings() {
        profile = config.getString("general.profile")?.uppercase(Locale.ROOT)?.takeIf { it in profiles } ?: "AUTO"
        debug = config.getBoolean("general.debug")
    }

    private fun start(rescue: Boolean = false): Boolean {
        if (session != null) return false
        val threshold = when (profile) {
            "SAFE" -> 49.0
            "BALANCED" -> 45.0
            "PERFORMANCE" -> 42.0
            "CUSTOM" -> config.getDouble("optimization.trigger-ms", 45.0).takeIf { it in 25.0..100.0 } ?: 45.0
            else -> 46.0
        }
        val active = AdaptiveSession(this, config.getInt("monitoring.window-ticks", 600).coerceIn(100, 2400),
            // profile != "SAFE" && config.getBoolean("optimization.allow-view-distance")
            profile != "SAFE" && (rescue || config.getBoolean("optimization.allow-view-distance")),
            config.getInt("optimization.minimum-view-distance", 6).coerceIn(2, 32), threshold,
            rescue || config.getBoolean("optimization.automatic", true),
            profile != "SAFE" && (rescue || config.getBoolean("optimization.allow-simulation-distance")),
            config.getInt("optimization.minimum-simulation-distance", 6).coerceIn(2, 32))
        try {
            active.start()
            session = active
            rescueMode = rescue
        } catch (failure: RuntimeException) {
            active.stop()
            messages.log("start-failed")
            if (debug) logger.log(java.util.logging.Level.WARNING, failure.message, failure)
            return false
        }
        return true
    }

    private fun stop() {
        session?.stop()
        session = null
    }

    internal fun stopIfCurrent(active: AdaptiveSession) {
        if (session === active) stop()
    }

    override fun onDisable() {
        server.servicesManager.unregister(leases)
        leases.shutdown()
        stop()
        dashboard.close()
        history?.close()
        reportTask?.cancel()
    }

    internal fun record(decision: Decision) {
        if (jdk.jfr.FlightRecorder.isAvailable()) OptimizationEvent().publish(decision)
        val serializer = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        val change = decision.change
        val line = messages.render("entry", mapOf("time" to decision.time.toString(),
            "before" to decimal(change.stats.p95), "after" to (decision.after?.p95?.let(::decimal) ?: "—"),
            "range" to (change.before.toString() + " → " + change.applied), "scope" to (change.world?.toString() ?: "AO"),
            "strategy" to change.strategy,
            "result" to serializer.serialize(messages.render(decision.result))))
        // history?.append(serializer.serialize(line))
        val measured = if (decision.beforeRate != null && decision.afterRate != null)
            line.append(messages.render("rescue-tps", mapOf("before" to decimal(decision.beforeRate), "after" to decimal(decision.afterRate))))
            else line
        history?.append(serializer.serialize(measured))
        // if (debug) messages.log(decision.result)
        val now = System.nanoTime()
        if (debug && (lastDecisionLog == 0L || now - lastDecisionLog >= 60_000_000_000L)) {
            lastDecisionLog = now
            messages.log(decision.result)
        }
    }

    internal fun nextProfile(): String = profiles.elementAt((profiles.indexOf(profile) + 1) % profiles.size)

    internal fun details(action: String): List<net.kyori.adventure.text.Component> = when (action) {
        "start", "stop" -> listOf(messages.render(if (session == null) "stopped" else "running"))
        "scan" -> session?.last?.let { listOf(messages.render("tick", tickValues(it))) } ?: listOf(messages.render("no-data"))
        "profile" -> listOf(messages.render("profile", mapOf("profile" to profile)))
        "memory" -> listOf(messages.render("heap", Diagnostics.memory()))
        "history" -> history?.entries().orEmpty().takeLast(3).map { messages.render("history-line", mapOf("line" to it)) }
        else -> emptyList()
    }

    internal fun allowed(sender: CommandSender, action: String) =
        sender.hasPermission("axionoptimize.admin") || sender.hasPermission("axionoptimize." + action)

    override fun onTabComplete(sender: CommandSender, command: Command, alias: String, args: Array<String>): List<String> {
        if (args.size == 1) return commands.filter { allowed(sender, it) && it.startsWith(args[0], true) }
        if (args.size == 2 && args[0] == "start" && allowed(sender, "start")) return listOf("rescue").filter { it.startsWith(args[1], true) }
        if (args.size == 2 && args[0] == "profile" && allowed(sender, "profile")) return profiles.filter { it.startsWith(args[1], true) }
        return emptyList()
    }

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<String>): Boolean {
        val action = args.firstOrNull()?.lowercase(Locale.ROOT) ?: "help"
        fun say(key: String, values: Map<String, String> = emptyMap()) = messages.send(sender, key, values)
        // if (action !in commands || args.size > (if (action in listOf("profile", "debug")) 2 else 1))
        if (action !in commands || args.size > (if (action in listOf("start", "profile", "debug", "leaks")) 2 else 1)) say("invalid")
        else if (!allowed(sender, action)) say("denied")
        else when (action) {
            "start" -> {
                val rescue = args.getOrNull(1)?.equals("rescue", true) == true
                when {
                    args.size == 2 && !rescue -> say("invalid")
                    rescue && profile == "SAFE" -> say("rescue-safe")
                    session != null && (!rescue || rescueMode) -> say("running")
                    else -> {
                        if (session != null) stop()
                        say(if (!start(rescue)) "start-failed" else if (rescue) "rescue-started"
                            else if (config.getBoolean("optimization.automatic", true)) "started" else "monitoring")
                    }
                }
            }
            "stop" -> { stop(); say("stopped") }
            "status" -> say(if (session == null) "stopped" else "running")
            "optimize" -> say(if (session?.optimize() == true) "trial" else "no-trial")
            "rollback" -> say(if (session?.rollback() == true) "rollback" else "no-change")
            "scan" -> {
                val stats = session?.last
                if (stats == null) say("no-data") else say("tick", tickValues(stats))
                session?.profiler?.cause()?.let { say("cause." + it.key, mapOf("count" to it.value.toString())) }
            }
            "memory" -> say("heap", Diagnostics.memory())
            "hardware" -> {
                say("hardware", Diagnostics.hardware())
                session?.profiler?.mainCpu?.let { say("main-cpu", mapOf("cpu" to decimal(it))) }
                session?.profiler?.linux?.let { linux ->
                    say("linux", mapOf("model" to (linux.model ?: "—"), "affinity" to (linux.affinity ?: "—"),
                        "rss" to (linux.rss ?: "—"), "quota" to (linux.quota ?: "—"), "limit" to (linux.memoryLimit ?: "—")))
                }
            }
            "gc" -> Diagnostics.gc().forEach { say("collector", it) }
            "threads" -> say("threads", Diagnostics.threads() + ("locks" to (session?.profiler?.deadlocks?.toString() ?: "—")))
            "leaks" -> {
                if (args.size == 2) {
                    if (args[1] == "jfr") retention(sender) else say("invalid")
                    return true
                }
                val retained = session?.profiler?.heap?.retained
                if (retained == null || retained.first < 2) say("no-data") else
                    say("retained", mapOf("count" to retained.first.toString(), "delta" to decimal(retained.second / 1048576.0)))
                say("leak-limit")
                checkLoaders(sender)
            }
            "plugins" -> {
                val frames = session?.profiler?.hotspots().orEmpty()
                if (frames.isEmpty()) say("no-data")
                for ((frame, count) in frames) say("frame", mapOf("method" to frame.toString(), "count" to count.toString()))
                session?.profiler?.owners()?.forEach { (name, count) ->
                    say("owner", mapOf("name" to name, "count" to count.toString()))
                }
            }
            "entities", "chunks" -> {
                if (action == "entities") session?.let {
                    say(if (it.spawnPatch) "entity-agent-on" else "entity-agent-off", mapOf("count" to it.effectPatches.toString()))
                }
                val counts = session?.chunks
                if (action == "chunks" && counts != null) say("churn", mapOf("load" to counts.loaded.toString(),
                    "gen" to counts.generated.toString(), "unload" to counts.unloaded.toString()))
                if (action == "chunks" && counts != null) say("tickets", mapOf("total" to counts.inspected.toString(),
                    "forced" to counts.forced.toString(), "tickets" to counts.ticketed.toString()))
                if (action == "entities") counts?.busiest()?.let { (sector, count) ->
                    say("spawn", mapOf("name" to (server.getWorld(sector.world)?.name ?: sector.world.toString()),
                        "x" to sector.x.toString(), "z" to sector.z.toString(), "count" to count.toString()))
                }
                server.worlds.forEach { world ->
                say("world", mapOf("world" to world.name, "entities" to world.entityCount.toString(),
                    "chunks" to world.chunkCount.toString(), "distance" to world.viewDistance.toString()))
                }
            }
            "network" -> {
                val players = server.onlinePlayers
                say("network", mapOf("count" to players.size.toString(),
                    "ping" to if (players.isEmpty()) "—" else decimal(players.map { it.ping }.average())))
            }
            "report" -> report(sender)
            "profile" -> {
                val next = args.getOrNull(1)?.uppercase(Locale.ROOT)
                if (next != null && next !in profiles) say("invalid") else {
                    if (next != null && next != profile) {
                        val active = session != null
                        stop()
                        profile = next
                        if (active) start()
                    }
                    say("profile", mapOf("profile" to profile))
                }
            }
            "history" -> {
                val lines = history?.entries().orEmpty()
                if (lines.isEmpty()) say("no-data")
                if (history?.failed == true) say("history-failed")
                lines.forEach { say("history-line", mapOf("line" to it)) }
            }
            "gui" -> if (sender is Player) dashboard.open(sender) else say("player-only")
            "debug" -> when (args.getOrNull(1)) {
                "on", "off", null -> { if (args.size == 2) debug = args[1] == "on"; say(if (debug) "debug-on" else "debug-off") }
                else -> say("invalid")
            }
            "config" -> {
                say("configuration", mapOf("version" to server.minecraftVersion, "platform" to server.name, "profile" to profile))
                audit(sender)
            }
            "reload" -> {
                val active = session != null
                stop()
                reloadConfig()
                readSettings()
                messages = MessageManager(this)
                if (active) start()
                say("reloaded")
            }
            "help" -> say("help", mapOf("commands" to commands.filter { allowed(sender, it) }.joinToString(", ")))
        }
        return true
    }

    private fun tickValues(stats: TickStats) = mapOf("tps" to decimal(server.tps[0]), "mean" to decimal(stats.mean),
        "median" to decimal(stats.median), "p95" to decimal(stats.p95), "p99" to decimal(stats.p99),
        "max" to decimal(stats.max), "deviation" to decimal(stats.deviation), "jitter" to decimal(stats.jitter),
        "spikes" to stats.spikes.toString())

    private fun report(sender: CommandSender) {
        if (reportTask != null) { messages.send(sender, "report-busy"); return }
        val stats = session?.last
        if (stats == null) { messages.send(sender, "no-data"); return }
        val serializer = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        val content = listOf(Instant.now().toString(), serializer.serialize(messages.render("tick", tickValues(stats))),
            serializer.serialize(messages.render("heap", Diagnostics.memory())),
            serializer.serialize(messages.render("hardware", Diagnostics.hardware()))).joinToString("\n")
        val target = dataFolder.toPath().resolve("report.txt")
        val recipient = (sender as? Player)?.uniqueId
        reportTask = server.scheduler.runTaskAsynchronously(this, Runnable {
            val result = try {
                Files.writeString(target, content)
                "report-ready"
            } catch (failure: java.io.IOException) { "report-failed" }
            if (isEnabled) server.scheduler.runTask(this, Runnable {
                reportTask = null
                val audience = if (recipient == null) server.consoleSender else server.getPlayer(recipient)
                if (audience != null) messages.send(audience, result)
            })
        })
    }

    private fun audit(sender: CommandSender) {
        if (auditing) { messages.send(sender, "audit-busy"); return }
        val recipient = (sender as? Player)?.uniqueId
        auditing = true
        server.scheduler.runTaskAsynchronously(this, Runnable {
            val result = runCatching { ServerConfigAudit.read() }
            if (isEnabled) server.scheduler.runTask(this, Runnable {
                auditing = false
                val audience = if (recipient == null) server.consoleSender else server.getPlayer(recipient)
                if (audience != null) {
                    val rows = result.getOrNull()
                    if (rows.isNullOrEmpty()) messages.send(audience, if (rows == null) "audit-failed" else "no-data")
                    rows.orEmpty().forEach { row -> messages.send(audience, "setting",
                        mapOf("file" to row.source, "key" to row.key, "value" to row.value)) }
                }
            })
        })
    }

    private fun retention(sender: CommandSender) {
        if (readingRetention) { messages.send(sender, "retention-busy"); return }
        val recipient = (sender as? Player)?.uniqueId
        val file = dataFolder.toPath().resolve("retention.jfr")
        readingRetention = true
        server.scheduler.runTaskAsynchronously(this, Runnable {
            val result = try { RetentionReport.read(file) } catch (failure: Exception) { null }
            if (isEnabled) server.scheduler.runTask(this, Runnable {
                readingRetention = false
                val audience = if (recipient == null) server.consoleSender else server.getPlayer(recipient)
                if (audience != null) {
                    if (result == null) messages.send(audience, "retention-failed") else {
                        if (result.weights.isEmpty() && result.roots.isEmpty()) messages.send(audience, "no-data")
                        for ((site, weight) in result.weights) messages.send(audience, "allocation-site", mapOf(
                            "type" to site.type, "method" to site.method, "mib" to decimal(weight / 1048576.0)))
                        for (path in result.roots) messages.send(audience, "retention-path", mapOf("path" to path))
                        if (result.limited) messages.send(audience, "retention-limited")
                    }
                }
            })
        })
    }

    private fun checkLoaders(sender: CommandSender) {
        if (checkingLoaders) return
        val recipient = (sender as? Player)?.uniqueId
        checkingLoaders = true
        server.scheduler.runTaskAsynchronously(this, Runnable {
            val findings = try { loaders.threads() } catch (failure: SecurityException) { null }
            if (isEnabled) server.scheduler.runTask(this, Runnable {
                checkingLoaders = false
                val audience = if (recipient == null) server.consoleSender else server.getPlayer(recipient)
                if (audience != null) {
                    if (findings == null) messages.send(audience, "loader-denied")
                    findings.orEmpty().forEach { (owner, thread) -> messages.send(audience, "loader-thread",
                        mapOf("owner" to owner, "thread" to thread)) }
                }
            })
        })
    }
}
