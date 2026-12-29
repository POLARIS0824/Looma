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

internal interface WindowsMemoryWatcherBackend {
    val pollIntervalMs: Long

    fun createNotificationHandle(): WinNT.HANDLE?

    fun queryNotification(handle: WinNT.HANDLE): Boolean

    fun closeHandle(handle: WinNT.HANDLE)
}

class DesktopSystemMemoryMonitor internal constructor(
    private val totalRamProvider: () -> Long,
    private val availableRamProvider: () -> Long,
    private val lowMemoryThresholdBytes: Long,
    private val osName: String,
    enableNativeWatcher: Boolean,
    private val watcherJoinTimeoutMs: Long,
    private val windowsWatcherBackend: WindowsMemoryWatcherBackend,
) : SystemMemoryMonitor {
    constructor(
        totalRamProvider: () -> Long = ::readOsTotalRamBytes,
        availableRamProvider: () -> Long = ::readOsAvailableRamBytes,
        lowMemoryThresholdBytes: Long = SystemMemoryMonitor.LOW_MEMORY_BYTES,
        osName: String = System.getProperty("os.name").orEmpty(),
        enableNativeWatcher: Boolean = true,
    ) : this(
        totalRamProvider = totalRamProvider,
        availableRamProvider = availableRamProvider,
        lowMemoryThresholdBytes = lowMemoryThresholdBytes,
        osName = osName,
        enableNativeWatcher = enableNativeWatcher,
        watcherJoinTimeoutMs = WINDOWS_WATCHER_JOIN_TIMEOUT_MS,
        windowsWatcherBackend = DefaultWindowsMemoryWatcherBackend,
    )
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
        var watcherStopped = true
        if (thread != null) {
            thread.interrupt()
            try {
                thread.join(watcherJoinTimeoutMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            watcherStopped = !thread.isAlive
        }
        val handle = windowsNotificationHandle
        windowsNotificationHandle = null
        if (watcherStopped && handle != null && handle != WinBase.INVALID_HANDLE_VALUE) {
            runCatching { windowsWatcherBackend.closeHandle(handle) }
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
            val handle = windowsWatcherBackend.createNotificationHandle()
            if (handle == null || handle == WinBase.INVALID_HANDLE_VALUE) return
            windowsNotificationHandle = handle
            val thread = Thread(
                {
                    while (!closed.get() && !Thread.currentThread().isInterrupted) {
                        val signaled = runCatching {
                            windowsWatcherBackend.queryNotification(handle)
                        }.getOrDefault(false)
                        if (closed.get() || Thread.currentThread().isInterrupted) {
                            break
                        }
                        if (signaled) {
                            notifyMemoryPressure()
                        }
                        try {
                            Thread.sleep(windowsWatcherBackend.pollIntervalMs)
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

    private object DefaultWindowsMemoryWatcherBackend : WindowsMemoryWatcherBackend {
        override val pollIntervalMs: Long = WINDOWS_POLL_INTERVAL_MS

        override fun createNotificationHandle(): WinNT.HANDLE? =
            WindowsMemoryKernel32.INSTANCE.CreateMemoryResourceNotification(
                LOW_MEMORY_RESOURCE_NOTIFICATION,
            )

        override fun queryNotification(handle: WinNT.HANDLE): Boolean {
            val state = IntByReference(0)
            val signaled = WindowsMemoryKernel32.INSTANCE.QueryMemoryResourceNotification(handle, state)
            return signaled && state.value != 0
        }

        override fun closeHandle(handle: WinNT.HANDLE) {
            Kernel32.INSTANCE.CloseHandle(handle)
        }
    }

    companion object {
        private const val LOW_MEMORY_RESOURCE_NOTIFICATION = 0
        private const val WINDOWS_POLL_INTERVAL_MS = 5_000L
        private const val WINDOWS_WATCHER_JOIN_TIMEOUT_MS = 1_000L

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
