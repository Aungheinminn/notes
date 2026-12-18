package com.aungheinmin.notes.data

const val HISTORY_LIMIT = 100
const val TYPING_COALESCE_MS = 1_500L

/**
 * Undo and redo for one editor session. Each step keeps the content after it and the selection from just before
 * it, so undoing puts the caret back where the change was made.
 */
class EditHistory(
    initial: RichValue,
    private val clock: () -> Long = System::currentTimeMillis,
    private val limit: Int = HISTORY_LIMIT,
) {
    private class Step(val value: RichValue, val selectionBefore: Pair<Int, Int>)

    private val steps = ArrayList<Step>().apply { add(Step(initial, initial.selectionStart to initial.selectionEnd)) }
    private var index = 0
    private var lastKind: EditKind? = null
    private var lastAt = 0L

    val canUndo: Boolean get() = index > 0
    val canRedo: Boolean get() = index < steps.lastIndex

    fun record(before: RichValue, after: RichValue, kind: EditKind) {
        val now = clock()
        val atEnd = index == steps.lastIndex
        while (steps.lastIndex > index) steps.removeAt(steps.lastIndex)
        val coalesce = atEnd && index > 0 && kind == EditKind.Typing && lastKind == EditKind.Typing &&
            now - lastAt < TYPING_COALESCE_MS
        if (coalesce) {
            steps[index] = Step(after, steps[index].selectionBefore)
        } else {
            steps += Step(after, before.selectionStart to before.selectionEnd)
            index++
            if (steps.size > limit) {
                steps.removeAt(0)
                index--
            }
        }
        lastKind = kind
        lastAt = now
    }

    fun undo(): RichValue? {
        if (!canUndo) return null
        val undone = steps[index--]
        lastKind = null
        val (start, end) = undone.selectionBefore
        return steps[index].value.withSelection(start, end)
    }

    fun redo(): RichValue? {
        if (!canRedo) return null
        lastKind = null
        return steps[++index].value
    }
}
