package org.yuan.axionOptimize

internal class InspectionQueue(private val limit: Int) {
    private val generated = LinkedHashSet<Sector>()
    private val loaded = LinkedHashSet<Sector>()
    private var priorityStreak = 0
    val size get() = generated.size + loaded.size

    fun offer(key: Sector, priority: Boolean) {
        if (key in generated || key in loaded || size >= limit) return
        if (priority) generated.add(key) else loaded.add(key)
    }

    fun poll(): Sector? {
        val queue = if (generated.isNotEmpty() && (loaded.isEmpty() || priorityStreak < 3)) generated else loaded
        val key = queue.firstOrNull() ?: return null
        queue.remove(key)
        priorityStreak = if (queue === generated) minOf(3, priorityStreak + 1) else 0
        return key
    }
}

