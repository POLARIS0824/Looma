package com.example.looma.feature.agent.data.local

internal class ThinkingStreamParser {
    private val pending = StringBuilder()
    private var inThinking = false
    private var activeTag = ""

    fun feed(chunk: String): Pair<String, String> {
        if (chunk.isEmpty()) return "" to ""
        pending.append(chunk)
        val visible = StringBuilder()
        val thinking = StringBuilder()

        while (pending.isNotEmpty()) {
            val current = pending.toString()
            if (!inThinking) {
                val openIdx = findEarliestOpenTag(current)
                if (openIdx >= 0) {
                    if (openIdx > 0) visible.append(current, 0, openIdx)
                    val tag = if (current.startsWith(THINK_OPEN, openIdx)) THINK_OPEN else THOUGHT_OPEN
                    pending.delete(0, openIdx + tag.length)
                    inThinking = true
                    activeTag = if (tag == THINK_OPEN) THINK_CLOSE else THOUGHT_CLOSE
                } else {
                    val holdback = partialPrefixLength(current, OPEN_TAGS)
                    val emitCount = current.length - holdback
                    if (emitCount > 0) {
                        visible.append(current, 0, emitCount)
                        pending.delete(0, emitCount)
                    }
                    break
                }
            } else {
                val closeIdx = current.indexOf(activeTag)
                if (closeIdx >= 0) {
                    if (closeIdx > 0) thinking.append(current, 0, closeIdx)
                    pending.delete(0, closeIdx + activeTag.length)
                    inThinking = false
                    activeTag = ""
                } else {
                    val holdback = partialPrefixLength(current, listOf(activeTag))
                    val emitCount = current.length - holdback
                    if (emitCount > 0) {
                        thinking.append(current, 0, emitCount)
                        pending.delete(0, emitCount)
                    }
                    break
                }
            }
        }
        return visible.toString() to thinking.toString()
    }

    fun flush(): Pair<String, String> {
        if (pending.isEmpty()) return "" to ""
        val remaining = pending.toString()
        pending.clear()
        return if (inThinking) {
            inThinking = false
            activeTag = ""
            "" to remaining
        } else {
            remaining to ""
        }
    }

    private fun findEarliestOpenTag(text: String): Int {
        val idx1 = text.indexOf(THINK_OPEN)
        val idx2 = text.indexOf(THOUGHT_OPEN)
        return when {
            idx1 < 0 -> idx2
            idx2 < 0 -> idx1
            else -> minOf(idx1, idx2)
        }
    }

    private fun partialPrefixLength(text: String, tags: List<String>): Int {
        var maxHoldback = 0
        for (tag in tags) {
            val maxCheck = minOf(tag.length - 1, text.length)
            for (len in maxCheck downTo 1) {
                if (text.endsWith(tag.substring(0, len))) {
                    if (len > maxHoldback) maxHoldback = len
                    break
                }
            }
        }
        return maxHoldback
    }

    private companion object {
        const val THINK_OPEN = "<think>"
        const val THINK_CLOSE = "</think>"
        const val THOUGHT_OPEN = "<thought>"
        const val THOUGHT_CLOSE = "</thought>"
        val OPEN_TAGS = listOf(THINK_OPEN, THOUGHT_OPEN)
    }
}
