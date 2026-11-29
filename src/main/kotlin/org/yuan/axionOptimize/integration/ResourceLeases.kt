package org.yuan.axionOptimize.integration

import org.bukkit.plugin.Plugin

interface ResourceLeases {
    fun register(owner: Plugin, resource: AutoCloseable): Boolean
    fun release(owner: Plugin, resource: AutoCloseable): Boolean
}

