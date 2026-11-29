package org.yuan.axionOptimize

import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.java.JavaPlugin

internal class MessageManager(private val plugin: JavaPlugin) {
    private val messages = YamlConfiguration.loadConfiguration(plugin.dataFolder.resolve("messages.yml"))
    private val format = MiniMessage.miniMessage()

    init {
        plugin.getResource("messages.yml")!!.bufferedReader(Charsets.UTF_8).use {
            messages.setDefaults(YamlConfiguration.loadConfiguration(it))
        }
    }

    fun render(key: String, values: Map<String, String> = emptyMap()): net.kyori.adventure.text.Component {
        val template = messages.getString(key) ?: error(key)
        val placeholders = values.map { (name, value) -> Placeholder.unparsed(name, value) }
        // recipient.sendMessage(prefix.append(format.deserialize(template, *placeholders.toTypedArray())))
        return format.deserialize(template, *placeholders.toTypedArray())
    }

    fun send(recipient: CommandSender, key: String, values: Map<String, String> = emptyMap()) {
        recipient.sendMessage(render("prefix").append(render(key, values)))
    }

    fun log(key: String) = send(plugin.server.consoleSender, key)
}
