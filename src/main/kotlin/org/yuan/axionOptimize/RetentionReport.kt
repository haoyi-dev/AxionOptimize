package org.yuan.axionOptimize

import jdk.jfr.consumer.RecordedObject
import jdk.jfr.consumer.RecordingFile
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

internal data class AllocationSite(val type: String, val method: String)
internal data class RetentionReport(val weights: Map<AllocationSite, Long>, val roots: List<String>, val limited: Boolean) {
    companion object {
        fun read(file: Path): RetentionReport {
            require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) <= 128L * 1024 * 1024)
            val sites = mutableMapOf<AllocationSite, Long>()
            val roots = linkedSetOf<String>()
            var limited = false
            RecordingFile(file).use { recording ->
                var events = 0
                while (recording.hasMoreEvents()) {
                    if (++events > 500_000 || Thread.currentThread().isInterrupted) { limited = true; break }
                    val event = recording.readEvent()
                    when (event.eventType.name) {
                        "jdk.ObjectAllocationSample" -> {
                            val frame = event.stackTrace?.frames?.firstOrNull()?.method
                            val site = AllocationSite(event.getClass("objectClass").name,
                                if (frame == null) "—" else frame.type.name + "." + frame.name)
                            if (sites.size < 2048 || site in sites)
                                sites[site] = (sites[site] ?: 0L) + event.getLong("weight")
                            else limited = true
                        }
                        "jdk.OldObjectSample" -> {
                            if (roots.size >= 8) { limited = true; continue }
                            val root = event.getValue<RecordedObject?>("root") ?: continue
                            var obj = event.getValue<RecordedObject?>("object")
                            val path = mutableListOf<String>()
                            while (obj != null && path.size < 12) {
                                val ref = obj.getValue<RecordedObject?>("referrer")
                                val field = ref?.getValue<RecordedObject?>("field")?.getString("name")
                                path.add(obj.getClass("type").name + (field?.let { " ← " + it } ?: ""))
                                obj = ref?.getValue("object")
                            }
                            if (obj != null) path.add("…")
                            roots.add(path.joinToString(" ← ") + " · " + root.getString("type"))
                        }
                    }
                }
            }
            return RetentionReport(sites.entries.sortedByDescending { it.value }.take(5).associate { it.toPair() }, roots.toList(), limited)
        }
    }
}

