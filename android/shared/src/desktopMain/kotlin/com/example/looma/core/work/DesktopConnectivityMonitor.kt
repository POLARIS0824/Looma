package com.example.looma.core.work

import java.net.NetworkInterface
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

data class DesktopInetAddressInfo(
    val isLoopbackAddress: Boolean,
    val isLinkLocalAddress: Boolean,
    val isAnyLocalAddress: Boolean = false,
    val isMulticastAddress: Boolean = false,
)

data class DesktopNetworkInterfaceInfo(
    val name: String,
    val displayName: String,
    val isUp: Boolean,
    val isLoopback: Boolean,
    val isVirtual: Boolean,
    val isPointToPoint: Boolean = false,
    val addresses: List<DesktopInetAddressInfo>,
)

interface DesktopConnectivityMonitor {
    fun isConnected(): Boolean

    val connectivityChanges: Flow<Boolean>
        get() = emptyFlow()
}

class DefaultDesktopConnectivityMonitor(
    private val hasActiveNetworkInterface: () -> Boolean = ::defaultHasActiveNetworkInterface,
    private val pollInterval: Duration = DEFAULT_POLL_INTERVAL,
    private val delayFn: suspend (Duration) -> Unit = { delay(it) },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DesktopConnectivityMonitor {
    override fun isConnected(): Boolean = hasActiveNetworkInterface()

    override val connectivityChanges: Flow<Boolean> = flow {
        var lastState = isConnected()
        emit(lastState)
        while (coroutineContext.isActive) {
            delayFn(pollInterval)
            val currentState = isConnected()
            if (currentState != lastState) {
                lastState = currentState
                emit(currentState)
            }
        }
    }.flowOn(ioDispatcher)

    companion object {
        val DEFAULT_POLL_INTERVAL: Duration = 5.seconds

        private val VIRTUAL_NAME_PREFIXES = listOf(
            "docker",
            "br-",
            "veth",
            "virbr",
            "vmnet",
            "vboxnet",
            "utun",
            "tun",
            "tap",
            "wg",
            "tailscale",
            "zt",
        )

        private val VIRTUAL_ADAPTER_TOKENS = listOf(
            "loopback",
            "vethernet",
            "hyper-v virtual",
            "hyper-v switch",
            "hyperv",
            "wsl",
            "docker",
            "vpn",
            "wintun",
            "wireguard",
            "tailscale",
            "zerotier",
            "openvpn",
            "tap-windows",
            "tunnel",
            "virtualbox",
            "vbox",
            "vmware",
            "vmnet",
            "virtual ethernet",
            "virtual adapter",
            "virtual miniport",
            "host-only",
            "teredo",
            "isatap",
            "6to4",
            "npcap",
            "hamachi",
            "nordlynx",
        )

        fun defaultHasActiveNetworkInterface(): Boolean =
            hasUsableNetworkInterface(defaultNetworkInterfaces())

        fun defaultNetworkInterfaces(): List<DesktopNetworkInterfaceInfo>? = try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            buildList {
                while (interfaces.hasMoreElements()) {
                    val iface = interfaces.nextElement()
                    val up = runCatching { iface.isUp }.getOrDefault(false)
                    val loopback = runCatching { iface.isLoopback }.getOrDefault(false)
                    val virtual = runCatching { iface.isVirtual }.getOrDefault(false)
                    val pointToPoint = runCatching { iface.isPointToPoint }.getOrDefault(false)
                    val addresses = buildList {
                        val inetAddresses = iface.inetAddresses
                        while (inetAddresses.hasMoreElements()) {
                            val addr = inetAddresses.nextElement()
                            add(
                                DesktopInetAddressInfo(
                                    isLoopbackAddress = addr.isLoopbackAddress,
                                    isLinkLocalAddress = addr.isLinkLocalAddress,
                                    isAnyLocalAddress = addr.isAnyLocalAddress,
                                    isMulticastAddress = addr.isMulticastAddress,
                                ),
                            )
                        }
                    }
                    add(
                        DesktopNetworkInterfaceInfo(
                            name = iface.name.orEmpty(),
                            displayName = iface.displayName.orEmpty(),
                            isUp = up,
                            isLoopback = loopback,
                            isVirtual = virtual,
                            isPointToPoint = pointToPoint,
                            addresses = addresses,
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            null
        }

        fun hasUsableNetworkInterface(interfaces: List<DesktopNetworkInterfaceInfo>?): Boolean {
            if (interfaces == null) return true
            return interfaces.any { iface ->
                iface.isUp &&
                    !iface.isLoopback &&
                    !iface.isVirtual &&
                    !isVirtualOrLoopbackAdapter(iface.name, iface.displayName) &&
                    iface.addresses.any { addr ->
                        !addr.isLoopbackAddress &&
                            !addr.isLinkLocalAddress &&
                            !addr.isAnyLocalAddress &&
                            !addr.isMulticastAddress
                    }
            }
        }

        fun isVirtualOrLoopbackAdapter(name: String, displayName: String): Boolean {
            val lowerName = name.lowercase()
            if (lowerName == "lo" || lowerName.startsWith("lo0")) return true
            if (VIRTUAL_NAME_PREFIXES.any { lowerName.startsWith(it) }) return true
            val combined = "$lowerName ${displayName.lowercase()}"
            return VIRTUAL_ADAPTER_TOKENS.any { combined.contains(it) }
        }
    }
}
