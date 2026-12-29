package com.example.looma.core.localmodel

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinNT
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopSystemMemoryMonitorTest {
    @Test
    fun closeJoinsWindowsWatcherThreadBeforeClosingHandle() {
        val events = CopyOnWriteArrayList<String>()
        val queryEntered = CountDownLatch(1)
        val watcherThreadRef = AtomicReference<Thread?>(null)
        val closeCalls = AtomicInteger(0)
        val fakeHandle = WinNT.HANDLE(Pointer.createConstant(0x1234L))

        val backend = object : WindowsMemoryWatcherBackend {
            override val pollIntervalMs: Long = 5_000L

            override fun createNotificationHandle(): WinNT.HANDLE = fakeHandle

            override fun queryNotification(handle: WinNT.HANDLE): Boolean {
                watcherThreadRef.set(Thread.currentThread())
                events.add("queryStart")
                queryEntered.countDown()
                try {
                    Thread.sleep(100L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
                events.add("queryEnd")
                return false
            }

            override fun closeHandle(handle: WinNT.HANDLE) {
                closeCalls.incrementAndGet()
                val watcher = watcherThreadRef.get()
                assertTrue(watcher != null && !watcher.isAlive)
                events.add("closeHandle")
            }
        }

        val monitor = DesktopSystemMemoryMonitor(
            totalRamProvider = { 16L * 1024L * 1024L * 1024L },
            availableRamProvider = { 8L * 1024L * 1024L * 1024L },
            lowMemoryThresholdBytes = SystemMemoryMonitor.LOW_MEMORY_BYTES,
            osName = "Windows 11",
            enableNativeWatcher = true,
            watcherJoinTimeoutMs = 2_000L,
            windowsWatcherBackend = backend,
        )

        assertTrue(queryEntered.await(2, TimeUnit.SECONDS))

        monitor.close()
        monitor.close()

        assertEquals(1, closeCalls.get())
        assertEquals(listOf("queryStart", "queryEnd", "closeHandle"), events)
        assertFalse(watcherThreadRef.get()!!.isAlive)
    }

    @Test
    fun closeSkipsHandleClosureWhenWatcherThreadDoesNotStopBeforeTimeout() {
        val queryEntered = CountDownLatch(1)
        val releaseWatcher = CountDownLatch(1)
        val watcherThreadRef = AtomicReference<Thread?>(null)
        val closeCalls = AtomicInteger(0)
        val fakeHandle = WinNT.HANDLE(Pointer.createConstant(0x5678L))

        val backend = object : WindowsMemoryWatcherBackend {
            override val pollIntervalMs: Long = 5_000L

            override fun createNotificationHandle(): WinNT.HANDLE = fakeHandle

            override fun queryNotification(handle: WinNT.HANDLE): Boolean {
                watcherThreadRef.set(Thread.currentThread())
                queryEntered.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (releaseWatcher.count > 0 && System.nanoTime() < deadline) {
                    try {
                        releaseWatcher.await(50, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                    }
                }
                return false
            }

            override fun closeHandle(handle: WinNT.HANDLE) {
                closeCalls.incrementAndGet()
            }
        }

        val monitor = DesktopSystemMemoryMonitor(
            totalRamProvider = { 16L * 1024L * 1024L * 1024L },
            availableRamProvider = { 8L * 1024L * 1024L * 1024L },
            lowMemoryThresholdBytes = SystemMemoryMonitor.LOW_MEMORY_BYTES,
            osName = "Windows 11",
            enableNativeWatcher = true,
            watcherJoinTimeoutMs = 150L,
            windowsWatcherBackend = backend,
        )

        try {
            assertTrue(queryEntered.await(2, TimeUnit.SECONDS))
            monitor.close()
            assertEquals(0, closeCalls.get())
            assertTrue(watcherThreadRef.get()!!.isAlive)
        } finally {
            releaseWatcher.countDown()
            watcherThreadRef.get()?.join(2_000L)
        }
    }
}
