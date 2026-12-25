package com.example.looma.feature.note.domain

expect class FenceLock() {
    fun <T> withLock(block: () -> T): T
}
