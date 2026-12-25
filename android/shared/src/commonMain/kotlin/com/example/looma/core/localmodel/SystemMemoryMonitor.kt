package com.example.looma.core.localmodel

import com.example.looma.core.storage.AppPaths

interface SystemMemoryMonitor : AutoCloseable {
    fun totalRamBytes(): Long

    fun isLowMemoryDevice(): Boolean

    fun registerPressureListener(listener: () -> Unit): AutoCloseable

    override fun close() {}

    companion object {
        const val LOW_MEMORY_BYTES = 6_000_000_000L
    }
}

expect fun createSystemMemoryMonitor(appPaths: AppPaths): SystemMemoryMonitor
