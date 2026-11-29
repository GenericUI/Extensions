package com.nexustools.genericui.ext.daemongui

import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Thread-safe bounded ring buffer storing [DaemonLogEntry] items with severity and text filtering.
 */
class DaemonLogBuffer(
    capacity: Int = 2_000
) {
    val capacity: Int = capacity.coerceAtLeast(1)

    private val lock = KNodePlatformLock()
    private val entries = ArrayDeque<DaemonLogEntry>()
    private var nextSequence: Long = 1L

    val size: Int
        get() = lock.withLock { entries.size }

    fun append(
        level: DaemonLogLevel = DaemonLogLevel.INFO,
        source: String = "stdout",
        message: String,
        timestampMs: Long = 0L
    ): DaemonLogEntry = lock.withLock {
        val entry = DaemonLogEntry(
            sequence = nextSequence++,
            timestampMs = timestampMs,
            level = level,
            source = source,
            message = message
        )
        if (entries.size >= capacity) {
            entries.removeFirst()
        }
        entries.addLast(entry)
        entry
    }

    fun appendEntry(entry: DaemonLogEntry): DaemonLogEntry = lock.withLock {
        val assigned = if (entry.sequence > 0L) {
            if (entry.sequence >= nextSequence) {
                nextSequence = entry.sequence + 1L
            }
            entry
        } else {
            entry.copy(sequence = nextSequence++)
        }
        if (entries.size >= capacity) {
            entries.removeFirst()
        }
        entries.addLast(assigned)
        assigned
    }

    fun snapshot(): List<DaemonLogEntry> = lock.withLock {
        entries.toList()
    }

    fun tail(limit: Int): List<DaemonLogEntry> = lock.withLock {
        if (limit <= 0 || entries.isEmpty()) return@withLock emptyList()
        val count = minOf(limit, entries.size)
        val start = entries.size - count
        val out = ArrayList<DaemonLogEntry>(count)
        for (i in start until entries.size) {
            out.add(entries[i])
        }
        out
    }

    fun filter(
        minimumLevel: DaemonLogLevel = DaemonLogLevel.TRACE,
        searchQuery: String = ""
    ): List<DaemonLogEntry> = lock.withLock {
        val needle = searchQuery.trim()
        entries.filter { entry ->
            entry.level.matchesMinimum(minimumLevel) &&
                (needle.isEmpty() ||
                    entry.message.contains(needle, ignoreCase = true) ||
                    entry.source.contains(needle, ignoreCase = true) ||
                    entry.level.label.contains(needle, ignoreCase = true))
        }
    }

    fun clear() {
        lock.withLock {
            entries.clear()
        }
    }

    fun exportText(
        minimumLevel: DaemonLogLevel = DaemonLogLevel.TRACE,
        searchQuery: String = ""
    ): String = filter(minimumLevel, searchQuery).joinToString("\n") { it.formatLine() }
}
