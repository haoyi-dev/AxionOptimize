package org.yuan.axionOptimize

import java.nio.file.Files
import java.nio.file.Path

internal data class LinuxMetrics(val model: String?, val affinity: String?, val rss: String?,
                                val quota: String?, val memoryLimit: String?) {
    companion object {
        private fun lines(path: Path): List<String> = try {
            Files.newBufferedReader(path).use { it.lineSequence().take(8192).toList() }
        } catch (failure: java.io.IOException) { emptyList() }
          catch (failure: SecurityException) { emptyList() }

        fun read(): LinuxMetrics? {
            if (!System.getProperty("os.name").equals("Linux", true)) return null
            val cpu = lines(Path.of("/proc/cpuinfo"))
            val status = lines(Path.of("/proc/self/status"))
            fun field(data: List<String>, key: String) =
                data.firstOrNull { it.substringBefore(':').trim() == key }?.substringAfter(':')?.trim()
            val root = Path.of("/sys/fs/cgroup")
            val group = lines(Path.of("/proc/self/cgroup")).firstOrNull { it.startsWith("0::/") }
                ?.substringAfter("0::/") ?: return LinuxMetrics(field(cpu, "model name"), field(status, "Cpus_allowed_list"),
                    field(status, "VmRSS"), null, null)
            val candidate = root.resolve(group).normalize()
            val dir = if (candidate.startsWith(root) && Files.isRegularFile(candidate.resolve("cgroup.procs"))) candidate else root
            return LinuxMetrics(field(cpu, "model name") ?: field(cpu, "Hardware"), field(status, "Cpus_allowed_list"),
                field(status, "VmRSS"), lines(dir.resolve("cpu.max")).firstOrNull(), lines(dir.resolve("memory.max")).firstOrNull())
        }
    }
}

