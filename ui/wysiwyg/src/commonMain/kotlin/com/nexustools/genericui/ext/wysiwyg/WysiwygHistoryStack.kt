package com.nexustools.genericui.ext.wysiwyg

/**
 * Coalescing undo/redo history stack storing immutable document snapshots for [WysiwygDocument].
 */
class WysiwygHistoryStack(
    private val maxEntries: Int = 200,
    private val coalesceWindowMs: Long = 600L
) {
    data class Snapshot(
        val blocks: List<WysiwygBlock>,
        val selection: WysiwygSelection,
        val coalesceKey: String? = null,
        val timestampMs: Long = 0L
    )

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val undoCount: Int
        get() = undoStack.size

    val redoCount: Int
        get() = redoStack.size

    /**
     * Records a pre-mutation [snapshot]. Consecutive entries sharing a non-null `coalesceKey`
     * within [coalesceWindowMs] keep the original pre-burst snapshot so typing a word undoes cleanly.
     */
    fun record(snapshot: Snapshot) {
        redoStack.clear()
        val prev = undoStack.lastOrNull()
        val canCoalesce = prev != null &&
            snapshot.coalesceKey != null &&
            prev.coalesceKey == snapshot.coalesceKey &&
            (snapshot.timestampMs - prev.timestampMs) in 0L..coalesceWindowMs
        if (canCoalesce && prev != null) {
            // Keep the earlier pre-edit blocks/selection, but advance timestamp so the typing burst continues coalescing.
            undoStack[undoStack.lastIndex] = prev.copy(timestampMs = snapshot.timestampMs)
            return
        }
        undoStack.addLast(snapshot)
        while (undoStack.size > maxEntries.coerceAtLeast(1)) {
            undoStack.removeFirst()
        }
    }

    fun undo(current: Snapshot): Snapshot? {
        if (undoStack.isEmpty()) return null
        val previous = undoStack.removeLast()
        redoStack.addLast(current.copy(coalesceKey = null))
        return previous
    }

    fun redo(current: Snapshot): Snapshot? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        undoStack.addLast(current.copy(coalesceKey = null))
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}
