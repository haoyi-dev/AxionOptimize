package org.yuan.axionOptimize

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal class HistoryStore(private val file: Path) : AutoCloseable {
    private val lock = Any()
    private val recent = ArrayDeque<String>(100)
    private val worker = Executors.newSingleThreadExecutor { work ->
        Thread(work, "AxionOptimize-history").apply { isDaemon = true }
    }
    private var writing = false
    private var revision = 0L
    @Volatile var failed = false
        private set

    init {
        worker.execute {
            try {
                val old = if (Files.isRegularFile(file)) Files.newBufferedReader(file).use { reader ->
                    reader.lineSequence().take(100).map { it.take(1024) }.toList()
                } else emptyList()
                synchronized(lock) {
                    for (line in old.asReversed()) {
                        if (recent.size == 100) break
                        recent.addFirst(line)
                    }
                }
            } catch (failure: java.io.IOException) { failed = true }
        }
    }

    fun entries() = synchronized(lock) { recent.takeLast(8) }

    fun append(line: String) {
        synchronized(lock) {
            if (recent.size == 100) recent.removeFirst()
            recent.addLast(line.replace('\n', ' ').replace('\r', ' ').take(1024))
            revision++
            if (writing) return
            writing = true
        }
        worker.execute(::flush)
    }

    private fun flush() {
        val temp = file.resolveSibling(file.fileName.toString() + ".tmp")
        try {
            while (true) {
                val (version, snapshot) = synchronized(lock) { revision to recent.toList() }
                Files.write(temp, snapshot)
                try {
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (failure: AtomicMoveNotSupportedException) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
                }
                synchronized(lock) {
                    failed = false
                    if (version == revision) { writing = false; return }
                }
            }
        } catch (failure: java.io.IOException) {
            synchronized(lock) { failed = true; writing = false }
        }
    }

    override fun close() {
        worker.shutdown()
        try {
            if (!worker.awaitTermination(1, TimeUnit.SECONDS)) worker.shutdownNow()
        } catch (interrupted: InterruptedException) {
            worker.shutdownNow()
            Thread.currentThread().interrupt()
        }
    }
}

