package com.example.looma.core.note

import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

fun moveAtomicallyWithRetry(
    source: Path,
    target: Path,
    replaceExisting: Boolean = true,
    maxAttempts: Int = 5,
    initialDelayMillis: Long = 20L,
    maxTotalDelayMillis: Long = 500L,
    sleeper: (Long) -> Unit = Thread::sleep,
    mover: (Path, Path, Array<out CopyOption>) -> Path = { s, t, opts -> Files.move(s, t, *opts) },
): Path {
    val atomicOptions: Array<CopyOption> = arrayOf(ATOMIC_MOVE, REPLACE_EXISTING)
    val fallbackOptions: Array<CopyOption> = arrayOf(REPLACE_EXISTING)
    val noReplaceOptions: Array<CopyOption> = emptyArray()
    val attempts = maxAttempts.coerceAtLeast(1)
    var delayMillis = initialDelayMillis.coerceAtLeast(1L)
    var totalDelayedMillis = 0L
    var lastAccessDenied: AccessDeniedException? = null

    for (attempt in 1..attempts) {
        try {
            return if (replaceExisting) {
                try {
                    mover(source, target, atomicOptions)
                } catch (_: AtomicMoveNotSupportedException) {
                    mover(source, target, fallbackOptions)
                }
            } else {
                mover(source, target, noReplaceOptions)
            }
        } catch (error: AccessDeniedException) {
            lastAccessDenied = error
            if (attempt >= attempts || totalDelayedMillis >= maxTotalDelayMillis) {
                throw error
            }
            val sleepMillis = minOf(delayMillis, maxTotalDelayMillis - totalDelayedMillis)
            if (sleepMillis > 0L) {
                sleeper(sleepMillis)
                totalDelayedMillis += sleepMillis
            }
            delayMillis = (delayMillis * 2L).coerceAtMost(maxTotalDelayMillis)
        }
    }
    throw lastAccessDenied ?: IllegalStateException("moveAtomicallyWithRetry exhausted attempts")
}
