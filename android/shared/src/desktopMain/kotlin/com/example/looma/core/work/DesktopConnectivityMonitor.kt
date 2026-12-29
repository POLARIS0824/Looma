package com.example.looma.core.work

import java.net.NetworkInterface
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

interface DesktopConnectivityMonitor {
    fun isConnected(): Boolean

    val connectivityChanges: Flow<Boolean>
        get() = emptyFlow()
}

class DefaultDesktopConnectivityMonitor(
    private val hasActiveNetworkInterface: () -> Boolean = ::defaultHasActiveNetworkInterface,
) : DesktopConnectivityMonitor {
    override fun isConnected(): Boolean = hasActiveNetworkInterface()

    companion object {
        fun defaultHasActiveNetworkInterface(): Boolean = try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return true
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (!addr.isLoopbackAddress) {
                        return true
                    }
                }
            }
            false
        } catch (_: Exception) {
            true
        }
    }
}
