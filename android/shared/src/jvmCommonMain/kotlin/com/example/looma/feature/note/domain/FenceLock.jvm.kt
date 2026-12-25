package com.example.looma.feature.note.domain

actual class FenceLock actual constructor() {
    actual fun <T> withLock(block: () -> T): T = synchronized(this) { block() }
}
