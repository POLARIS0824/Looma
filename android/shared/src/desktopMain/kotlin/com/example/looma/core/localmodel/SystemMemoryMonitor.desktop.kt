package com.example.looma.core.localmodel

import com.example.looma.core.storage.AppPaths
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory
import java.lang.management.MemoryNotificationInfo
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import javax.management.NotificationEmitter
import javax.management.NotificationListener

class DesktopSystemMemoryMonitor(
    private val totalRamProvider: () -> Long = ::readOsTotalRamBytes,
    private val availableRamProvider: () -> Long = ::readOsAvailableRamBytes,
    private val lowMemoryThresholdBytes: Long = SystemMemoryMonitor.LOW_MEMORY_BYTES,
    private val osName: String = System.getProperty("os.name").orEmpty(),
    enableNativeWatcher: Boolean = true,
) : SystemMemoryMonitor {
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val closed = AtomicBoolean(false)
    private var jvmEmitter: NotificationEmitter? = null
    private var jvmListener: NotificationListener? = null
    private var windowsWatcherThread: Thread? = null
    private var windowsNotificationHandle: WinNT.HANDLE? = null

    init {
        attachJvmMemoryListener()
        if (enableNativeWatcher && osName.contains("win", ignoreCase = true)) {
            startWindowsLowMemoryWatcher()
        }
    }

    override fun totalRamBytes(): Long = runCatching(totalRamProvider).getOrDefault(0L).coerceAtLeast(0L)

    override fun isLowMemoryDevice(): Boolean {
        val total = totalRamBytes()
        if (total in 1L until lowMemoryThresholdBytes) return true
        val available = runCatching(availableRamProvider).getOrDefault(-1L)
        if (total > 0L && available in 0L until (total / 10L)) return true
        return false
    }

    override fun registerPressureListener(listener: () -> Unit): AutoCloseable {
        if (closed.get()) return AutoCloseable {}
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun notifyMemoryPressure() {
        if (closed.get()) return
        listeners.forEach { listener -> runCatching { listener() } }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        listeners.clear()
        val emitter = jvmEmitter
        val listener = jvmListener
        jvmEmitter = null
        jvmListener = null
        if (emitter != null && listener != null) {
            runCatching { emitter.removeNotificationListener(listener) }
        }
        val thread = windowsWatcherThread
        windowsWatcherThread = null
        thread?.interrupt()
        val handle = windowsNotificationHandle
        windowsNotificationHandle = null
        if (handle != null && handle != WinBase.INVALID_HANDLE_VALUE) {
            runCatching { Kernel32.INSTANCE.CloseHandle(handle) }
        }
    }

    private fun attachJvmMemoryListener() {
        runCatching {
            val emitter = ManagementFactory.getMemoryMXBean() as? NotificationEmitter ?: return
            val listener = NotificationListener { notification, _ ->
                if (notification.type == MemoryNotificationInfo.MEMORY_THRESHOLD_EXCEEDED ||
                    notification.type == MemoryNotificationInfo.MEMORY_COLLECTION_THRESHOLD_EXCEEDED
                ) {
                    notifyMemoryPressure()
                }
            }
            emitter.addNotificationListener(listener, null, null)
            jvmEmitter = emitter
            jvmListener = listener
        }
    }

    private fun startWindowsLowMemoryWatcher() {
        runCatching {
            val handle = WindowsMemoryKernel32.INSTANCE.CreateMemoryResourceNotification(
                LOW_MEMORY_RESOURCE_NOTIFICATION,
            )
            if (handle == null || handle == WinBase.INVALID_HANDLE_VALUE) return
            windowsNotificationHandle = handle
            val thread = Thread(
                {
                    val state = IntByReference(0)
                    while (!closed.get() && !Thread.currentThread().isInterrupted) {
                        val signaled = runCatching {
                            WindowsMemoryKernel32.INSTANCE.QueryMemoryResourceNotification(handle, state)
                        }.getOrDefault(false)
                        if (signaled && state.value != 0) {
                            notifyMemoryPressure()
                        }
                        try {
                            Thread.sleep(WINDOWS_POLL_INTERVAL_MS)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                },
                "looma-win-memory-monitor",
            )
            thread.isDaemon = true
            windowsWatcherThread = thread
            thread.start()
        }
    }

    private interface WindowsMemoryKernel32 : StdCallLibrary {
        fun CreateMemoryResourceNotification(notificationType: Int): WinNT.HANDLE?

        fun QueryMemoryResourceNotification(resourceNotificationHandle: WinNT.HANDLE, resourceState: IntByReference): Boolean

        fun GlobalMemoryStatusEx(buffer: MemoryStatusEx): Boolean

        companion object {
            val INSTANCE: WindowsMemoryKernel32 by lazy {
                Native.load("kernel32", WindowsMemoryKernel32::class.java)
            }
        }
    }

    @Structure.FieldOrder(
        "dwLength",
        "dwMemoryLoad",
        "ullTotalPhys",
        "ullAvailPhys",
        "ullTotalPageFile",
        "ullAvailPageFile",
        "ullTotalVirtual",
        "ullAvailVirtual",
        "ullAvailExtendedVirtual",
    )
    private class MemoryStatusEx : Structure() {
        @JvmField
        var dwLength: Int = size()

        @JvmField
        var dwMemoryLoad: Int = 0

        @JvmField
        var ullTotalPhys: Long = 0

        @JvmField
        var ullAvailPhys: Long = 0

        @JvmField
        var ullTotalPageFile: Long = 0

        @JvmField
        var ullAvailPageFile: Long = 0

        @JvmField
        var ullTotalVirtual: Long = 0

        @JvmField
        var ullAvailVirtual: Long = 0

        @JvmField
        var ullAvailExtendedVirtual: Long = 0
    }

    companion object {
        private const val LOW_MEMORY_RESOURCE_NOTIFICATION = 0
        private const val WINDOWS_POLL_INTERVAL_MS = 5_000L

        fun readOsTotalRamBytes(): Long {
            val osBean = ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean
            val total = osBean?.totalMemorySize ?: 0L
            if (total > 0L) return total
            return Runtime.getRuntime().maxMemory().coerceAtLeast(0L)
        }

        fun readOsAvailableRamBytes(): Long {
            val osBean = ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean
            return osBean?.freeMemorySize ?: -1L
        }
    }
}

actual fun createSystemMemoryMonitor(appPaths: AppPaths): SystemMemoryMonitor =
    DesktopSystemMemoryMonitor()
