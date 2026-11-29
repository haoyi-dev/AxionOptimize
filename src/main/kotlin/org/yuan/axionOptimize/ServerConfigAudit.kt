package org.yuan.axionOptimize

import org.bukkit.configuration.file.YamlConfiguration
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

internal data class ConfigValue(val source: String, val key: String, val value: String)

internal object ServerConfigAudit {
    private val keys = mapOf(
        "bukkit.yml" to listOf("ticks-per.autosave", "spawn-limits.monsters"),
        "spigot.yml" to listOf("world-settings.default.mob-spawn-range", "world-settings.default.ticks-per.hopper-transfer"),
        "config/paper-global.yml" to listOf("chunk-system.io-threads", "chunk-system.worker-threads"),
        "config/paper-world-defaults.yml" to listOf("chunks.delay-chunk-unloads-by", "entities.spawning.per-player-mob-spawns"),
        "purpur.yml" to listOf("settings.lagging-threshold")
    )

    fun read(): List<ConfigValue> {
        val result = mutableListOf<ConfigValue>()
        val properties = Path.of("server.properties")
        if (readable(properties)) {
            val values = Properties()
            Files.newBufferedReader(properties).use(values::load)
            for (key in listOf("view-distance", "simulation-distance", "network-compression-threshold")) {
                values.getProperty(key)?.let { result.add(ConfigValue("server.properties", key, it.take(80))) }
            }
        }
        for ((source, settings) in keys) {
            val path = Path.of(source)
            if (!readable(path)) continue
            val yaml = YamlConfiguration()
            Files.newBufferedReader(path).use(yaml::load)
            for (key in settings) {
                val value = yaml.get(key)
                if (value is Number || value is Boolean || value is String)
                    result.add(ConfigValue(source, key, value.toString().take(80)))
            }
        }
        return result
    }

    private fun readable(path: Path) = Files.isRegularFile(path) && Files.size(path) <= 1_048_576L
}

