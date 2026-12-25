package com.example.looma.core.localmodel

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import com.example.looma.core.storage.AppPaths
import java.util.concurrent.CopyOnWriteArrayList

class AndroidSystemMemoryMonitor(
    context: Context,
) : SystemMemoryMonitor {
    private val appContext = context.applicationContext
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    override fun totalRamBytes(): Long {
        val manager = appContext.getSystemService(ActivityManager::class.java) ?: return 0L
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.totalMem
    }

    override fun isLowMemoryDevice(): Boolean {
        val manager = appContext.getSystemService(ActivityManager::class.java) ?: return false
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return manager.isLowRamDevice || info.totalMem < SystemMemoryMonitor.LOW_MEMORY_BYTES
    }

    override fun registerPressureListener(listener: () -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            listeners.forEach { listener -> runCatching { listener() } }
        }
    }

    override fun close() {
        listeners.clear()
    }
}

actual fun createSystemMemoryMonitor(appPaths: AppPaths): SystemMemoryMonitor =
    AndroidSystemMemoryMonitor(appPaths.applicationContext)
