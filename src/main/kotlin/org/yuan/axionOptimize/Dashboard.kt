package org.yuan.axionOptimize

import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack

internal class Dashboard(private val plugin: AxionOptimize) : Listener {
    private class Panel : InventoryHolder {
        lateinit var contents: Inventory
        override fun getInventory() = contents
    }

    private val actions = listOf("start" to Material.LIME_DYE, "stop" to Material.RED_DYE,
        "scan" to Material.CLOCK, "memory" to Material.COMPARATOR, "profile" to Material.BOOK,
        "history" to Material.PAPER, "rollback" to Material.ARROW)

    fun open(player: Player) {
        val panel = Panel()
        panel.contents = plugin.server.createInventory(panel, 9, plugin.messages.render("dashboard"))
        for ((slot, action) in actions.withIndex()) {
            val item = ItemStack(action.second)
            item.editMeta { meta ->
                meta.displayName(plugin.messages.render("actions." + action.first))
                if (plugin.allowed(player, action.first)) meta.lore(plugin.details(action.first))
            }
            panel.contents.setItem(slot, item)
        }
        player.openInventory(panel.contents)
    }

    @EventHandler
    fun click(event: InventoryClickEvent) {
        if (event.view.topInventory.holder !is Panel) return
        event.isCancelled = true
        val player = event.whoClicked as? Player ?: return
        val command = actions.getOrNull(event.rawSlot)?.first ?: return
        val next = if (command == "profile") "profile " + plugin.nextProfile() else command
        player.performCommand("axionoptimize:ao " + next)
    }

    @EventHandler
    fun drag(event: InventoryDragEvent) {
        if (event.view.topInventory.holder is Panel) event.isCancelled = true
    }

    fun close() {
        plugin.server.onlinePlayers.filter { it.openInventory.topInventory.holder is Panel }.forEach { it.closeInventory() }
    }
}

