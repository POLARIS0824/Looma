package com.example.looma.core.work

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultDesktopConnectivityMonitorTest {

    private fun routableAddress() = DesktopInetAddressInfo(
        isLoopbackAddress = false,
        isLinkLocalAddress = false,
    )

    private fun loopbackAddress() = DesktopInetAddressInfo(
        isLoopbackAddress = true,
        isLinkLocalAddress = false,
    )

    private fun linkLocalAddress() = DesktopInetAddressInfo(
        isLoopbackAddress = false,
        isLinkLocalAddress = true,
    )

    @Test
    fun virtualLoopbackAndLinkLocalOnlyInterfacesEvaluateAsOffline() {
        val virtualOnlyInterfaces = listOf(
            DesktopNetworkInterfaceInfo(
                name = "lo",
                displayName = "Software Loopback Interface 1",
                isUp = true,
                isLoopback = true,
                isVirtual = false,
                addresses = listOf(loopbackAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "eth0",
                displayName = "vEthernet (Default Switch)",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(routableAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "eth1",
                displayName = "Hyper-V Virtual Ethernet Adapter #2",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(routableAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "eth2",
                displayName = "vEthernet (WSL (Hyper-V firewall))",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(routableAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "docker0",
                displayName = "vEthernet (DockerNAT)",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(routableAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "tun0",
                displayName = "Wintun Userspace Tunnel",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(routableAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "net4",
                displayName = "Cisco AnyConnect VPN Virtual Miniport Adapter",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(routableAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "wg0",
                displayName = "WireGuard Tunnel",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(routableAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "wlan0",
                displayName = "Intel(R) Wi-Fi 6E AX211 160MHz",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(linkLocalAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "eth3",
                displayName = "Realtek PCIe GbE Family Controller",
                isUp = false,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(routableAddress()),
            ),
        )

        val monitor = DefaultDesktopConnectivityMonitor(
            hasActiveNetworkInterface = {
                DefaultDesktopConnectivityMonitor.hasUsableNetworkInterface(virtualOnlyInterfaces)
            },
        )
        assertFalse(monitor.isConnected())
    }

    @Test
    fun activePhysicalInterfaceWithRoutableAddressEvaluatesAsOnlineAlongsideVirtualAdapters() {
        val mixedInterfaces = listOf(
            DesktopNetworkInterfaceInfo(
                name = "eth0",
                displayName = "vEthernet (WSL)",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(routableAddress()),
            ),
            DesktopNetworkInterfaceInfo(
                name = "wlan0",
                displayName = "Intel(R) Wi-Fi 6E AX211 160MHz",
                isUp = true,
                isLoopback = false,
                isVirtual = false,
                addresses = listOf(linkLocalAddress(), routableAddress()),
            ),
        )

        assertTrue(DefaultDesktopConnectivityMonitor.hasUsableNetworkInterface(mixedInterfaces))
        assertTrue(DefaultDesktopConnectivityMonitor.hasUsableNetworkInterface(null))
    }

    @Test
    fun connectivityChangesEmitsOnlyDistinctStateTransitions() = runBlocking {
        val states = listOf(false, false, true, true, false, true)
        val index = AtomicInteger(0)
        val monitor = DefaultDesktopConnectivityMonitor(
            hasActiveNetworkInterface = {
                val i = index.getAndIncrement().coerceAtMost(states.lastIndex)
                states[i]
            },
            pollInterval = 1.milliseconds,
            delayFn = {},
        )

        val emitted = withTimeout(5_000) {
            monitor.connectivityChanges.take(4).toList()
        }
        assertEquals(listOf(false, true, false, true), emitted)
    }

    @Test
    fun polledReconnectAutomaticallyWakesQueuedNetworkWorkWithoutWindowFocus(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val online = AtomicBoolean(false)
        val pollTick = Channel<Unit>(Channel.UNLIMITED)
        val monitor = DefaultDesktopConnectivityMonitor(
            hasActiveNetworkInterface = { online.get() },
            pollInterval = 10.milliseconds,
            delayFn = { pollTick.receive() },
        )
        val runner = DesktopWorkRunner(
            parentScope = scope,
            offlinePollInterval = 1.hours,
            connectivityMonitor = monitor,
        )
        try {
            val completed = CompletableDeferred<Unit>()
            runner.enqueue("polled-reconnect", UniqueWorkPolicy.KEEP, requiresNetwork = true) {
                completed.complete(Unit)
            }
            withTimeout(5_000) {
                runner.observe("polled-reconnect").first { it == DesktopWorkState.Queued }
            }

            pollTick.trySend(Unit)
            assertEquals(DesktopWorkState.Queued, runner.observe("polled-reconnect").value)

            online.set(true)
            pollTick.trySend(Unit)
            withTimeout(5_000) { completed.await() }
            withTimeout(5_000) {
                runner.observe("polled-reconnect").first { it == DesktopWorkState.Succeeded }
            }
        } finally {
            runner.close()
            scope.cancel()
            pollTick.close()
        }
    }
}
