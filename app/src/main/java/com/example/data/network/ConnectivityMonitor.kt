package com.example.data.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.domain.model.WifiLinkMetrics
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.net.Inet4Address
import java.net.Inet6Address

sealed interface NetworkSwitchSignal {
    data object SwitchedTransport : NetworkSwitchSignal
    data object ConnectionLost : NetworkSwitchSignal
}

class ConnectivityMonitor(private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun snapshot(): NetworkEnvironment {
        val activeNetwork = connectivityManager.activeNetwork
            ?: return NetworkEnvironment(
                transport = NetworkTransport.OFFLINE,
                isConnected = false,
                hasLocationPermission = hasLocationPermission()
            )
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
            ?: return NetworkEnvironment(
                transport = NetworkTransport.OFFLINE,
                isConnected = false,
                hasLocationPermission = hasLocationPermission()
            )

        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val transport = resolveTransport(caps, hasInternet)
        val locationGranted = hasLocationPermission()
        val ssid = if (transport == NetworkTransport.WIFI && locationGranted) {
            resolveWifiSsid(caps)
        } else {
            null
        }

        val wifiMetrics = if (transport == NetworkTransport.WIFI) {
            captureWifiLinkMetrics()
        } else {
            null
        }

        return NetworkEnvironment(
            transport = transport,
            isConnected = hasInternet,
            isMetered = isMetered,
            isValidated = isValidated,
            isVpn = isVpn,
            wifiSsid = ssid,
            wifiRssiDbm = wifiMetrics?.rssiDbm,
            wifiLinkSpeedMbps = wifiMetrics?.linkSpeedMbps,
            wifiFrequencyMhz = wifiMetrics?.frequencyMhz,
            hasLocationPermission = locationGranted,
            networkHandle = activeNetwork.networkHandle
        )
    }

    fun observeEnvironment(): Flow<NetworkEnvironment> = callbackFlow {
        trySend(snapshot())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(snapshot())
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                trySend(snapshot())
            }

            override fun onLost(network: Network) {
                trySend(snapshot())
            }
        }
        runCatching { connectivityManager.registerDefaultNetworkCallback(callback) }
        awaitClose {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }

    /**
     * Monitors active connectivity during a benchmark and emits immediately if the device
     * switches between Wi-Fi and cellular or drops connectivity mid-test.
     */
    fun observeMidTestSwitch(
        initialTransport: NetworkTransport,
        initialHandle: Long
    ): Flow<NetworkSwitchSignal> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val snap = snapshot()
                if (snap.transport != initialTransport ||
                    (initialHandle != -1L && network.networkHandle != initialHandle)
                ) {
                    trySend(NetworkSwitchSignal.SwitchedTransport)
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                val currentTransport = resolveTransport(
                    networkCapabilities,
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                )
                if (currentTransport == NetworkTransport.OFFLINE) {
                    trySend(NetworkSwitchSignal.ConnectionLost)
                } else if (currentTransport != initialTransport) {
                    trySend(NetworkSwitchSignal.SwitchedTransport)
                }
            }

            override fun onLost(network: Network) {
                val snap = snapshot()
                if (!snap.isConnected || snap.transport == NetworkTransport.OFFLINE) {
                    trySend(NetworkSwitchSignal.ConnectionLost)
                } else if (snap.transport != initialTransport) {
                    trySend(NetworkSwitchSignal.SwitchedTransport)
                }
            }
        }
        runCatching { connectivityManager.registerDefaultNetworkCallback(callback) }
        awaitClose {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }

    private fun resolveTransport(
        caps: NetworkCapabilities,
        hasInternet: Boolean
    ): NetworkTransport {
        if (!hasInternet) return NetworkTransport.OFFLINE
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransport.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransport.ETHERNET
            else -> NetworkTransport.UNKNOWN
        }
    }

    fun captureWifiLinkMetrics(): WifiLinkMetrics {
        val activeNetwork = connectivityManager.activeNetwork ?: return WifiLinkMetrics()
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
            ?: return WifiLinkMetrics()

        val downKbps = caps.linkDownstreamBandwidthKbps.coerceAtLeast(0)
        val upKbps = caps.linkUpstreamBandwidthKbps.coerceAtLeast(0)
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return WifiLinkMetrics(
                downstreamBandwidthKbps = downKbps,
                upstreamBandwidthKbps = upKbps
            )
        }

        val wifiInfo: WifiInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (caps.transportInfo as? WifiInfo)
        } else {
            null
        } ?: @Suppress("DEPRECATION") wifiManager?.connectionInfo

        val rssi = wifiInfo?.rssi?.takeIf { it in -127..-1 }
        val linkSpeed = wifiInfo?.linkSpeed?.takeIf { it > 0 }
        val freq = wifiInfo?.frequency?.takeIf { it > 0 }

        return WifiLinkMetrics(
            rssiDbm = rssi,
            linkSpeedMbps = linkSpeed,
            frequencyMhz = freq,
            downstreamBandwidthKbps = downKbps,
            upstreamBandwidthKbps = upKbps
        )
    }

    fun getGatewayIpAddress(): String? {
        val activeNetwork = connectivityManager.activeNetwork ?: return null
        val linkProps = runCatching {
            connectivityManager.getLinkProperties(activeNetwork)
        }.getOrNull() ?: return null

        val defaultIpv4 = linkProps.routes.firstOrNull { route ->
            route.isDefaultRoute && route.gateway is Inet4Address
        }?.gateway?.hostAddress

        val anyDefault = defaultIpv4 ?: linkProps.routes.firstOrNull { route ->
            val gw = route.gateway
            route.isDefaultRoute && gw != null && !gw.isAnyLocalAddress
        }?.gateway?.hostAddress

        return anyDefault?.substringBefore('%')
    }

    /**
     * Returns (localIpv4, localGlobalIpv6) assigned to the active network interface.
     */
    fun getLocalIpAddresses(): Pair<String?, String?> {
        val activeNetwork = connectivityManager.activeNetwork ?: return Pair(null, null)
        val linkProps = runCatching {
            connectivityManager.getLinkProperties(activeNetwork)
        }.getOrNull() ?: return Pair(null, null)

        var ipv4: String? = null
        var ipv6: String? = null
        for (linkAddr in linkProps.linkAddresses) {
            val addr = linkAddr.address ?: continue
            if (addr.isLoopbackAddress) continue
            if (addr is Inet4Address && ipv4 == null) {
                ipv4 = addr.hostAddress
            } else if (addr is Inet6Address && !addr.isLinkLocalAddress && ipv6 == null) {
                ipv6 = addr.hostAddress?.substringBefore('%')
            }
        }
        return Pair(ipv4, ipv6)
    }

    /**
     * Zero-permission read of active LinkProperties privacy indicators (Private DNS / DoT & HTTP proxy).
     */
    fun captureLinkPrivacySignals(): LinkPrivacySignals {
        val activeNetwork = connectivityManager.activeNetwork ?: return LinkPrivacySignals()
        val linkProps = runCatching {
            connectivityManager.getLinkProperties(activeNetwork)
        }.getOrNull() ?: return LinkPrivacySignals()

        val privateDnsActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { linkProps.isPrivateDnsActive }.getOrDefault(false)
        } else {
            false
        }
        val privateDnsServer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { linkProps.privateDnsServerName }.getOrNull()
        } else {
            null
        }
        val proxyInfo = runCatching { linkProps.httpProxy }.getOrNull()
        val proxyHost = proxyInfo?.host?.takeIf { it.isNotBlank() }
        val proxyPort = proxyInfo?.port?.takeIf { it > 0 }

        return LinkPrivacySignals(
            privateDnsActive = privateDnsActive,
            privateDnsServerName = privateDnsServer,
            httpProxyHost = proxyHost,
            httpProxyPort = proxyPort
        )
    }

    private fun resolveWifiSsid(caps: NetworkCapabilities): String? {
        val fromCaps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (caps.transportInfo as? WifiInfo)?.ssid
        } else {
            null
        }
        @Suppress("DEPRECATION")
        val rawSsid = fromCaps ?: wifiManager?.connectionInfo?.ssid
        val cleaned = rawSsid?.trim()?.removeSurrounding("\"")
        return if (cleaned.isNullOrBlank() || cleaned.equals("<unknown ssid>", ignoreCase = true)) {
            null
        } else {
            cleaned
        }
    }
}

data class LinkPrivacySignals(
    val privateDnsActive: Boolean = false,
    val privateDnsServerName: String? = null,
    val httpProxyHost: String? = null,
    val httpProxyPort: Int? = null
)
