package com.example.printing

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Native Android Wi-Fi Direct Engine.
 *
 * Inspects BOTH:
 * 1. Android WifiP2pManager group/connection info (for true P2P group owner IPs like 192.168.49.1)
 * 2. Active Wi-Fi Direct SoftAP links (like HP Smart Tank 580-590 "DIRECT-xx-HP Smart Tank" on 192.168.223.1)
 *    via WifiNetworkBinder's dynamic LinkProperties & gateway inspection — ZERO hardcoded printer IPs!
 */
class WifiDirectEngine(
    private val context: Context,
    private val wifiBinder: WifiNetworkBinder
) {
    data class WifiDirectState(
        val isWifiDirectActive: Boolean = false,
        val detectedGatewayIp: String? = null,
        val p2pGroupOwnerIp: String? = null,
        val localIp: String? = null,
        val cellularRoutingWarning: Boolean = false,
        val summary: String = "Idle"
    )

    private val p2pManager: WifiP2pManager? =
        context.applicationContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private val p2pChannel: WifiP2pManager.Channel? = runCatching {
        p2pManager?.initialize(context.applicationContext, Looper.getMainLooper(), null)
    }.getOrNull()

    private val _state = MutableStateFlow(WifiDirectState())
    val state: StateFlow<WifiDirectState> = _state.asStateFlow()

    /**
     * Refreshes Wi-Fi Direct status and invokes [onCandidateIpDiscovered] for every live
     * gateway / P2P group owner IP detected on active Wi-Fi interfaces.
     */
    @SuppressLint("MissingPermission")
    fun inspectAndTriggerProbe(onCandidateIpDiscovered: (String) -> Unit) {
        val snap = wifiBinder.inspectLocalNetwork()
        val candidates = wifiBinder.getActiveDirectGatewayCandidates().toMutableSet()

        _state.value = WifiDirectState(
            isWifiDirectActive = snap.wifiDirectDetected,
            detectedGatewayIp = snap.gatewayIpv4,
            localIp = snap.localIpv4,
            cellularRoutingWarning = snap.hasWifiNetwork && !snap.wifiHasInternet && snap.isCellularDefault,
            summary = when {
                snap.wifiDirectDetected && snap.gatewayIpv4 != null ->
                    "Wi-Fi Direct active (Local ${snap.localIpv4 ?: "?"}, Printer Gateway ${snap.gatewayIpv4}) — Wi-Fi socket binding active"
                snap.hasWifiNetwork ->
                    "Local Wi-Fi active (${snap.localIpv4 ?: "connected"})"
                snap.hasEthernetNetwork ->
                    "Ethernet active (${snap.localIpv4 ?: "connected"})"
                else -> "Not connected to local Wi-Fi or Wi-Fi Direct"
            }
        )

        candidates.forEach { ip -> onCandidateIpDiscovered(ip) }

        // Also query Android WifiP2pManager if permitted (catches P2P group-owner printers)
        val mgr = p2pManager
        val ch = p2pChannel
        if (hasNearbyWifiPermission() && mgr != null && ch != null) {
            runCatching {
                mgr.requestConnectionInfo(ch) { info: WifiP2pInfo? ->
                    val goIp = info?.groupOwnerAddress?.hostAddress
                    if (info?.groupFormed == true && !goIp.isNullOrBlank()) {
                        _state.value = _state.value.copy(
                            isWifiDirectActive = true,
                            p2pGroupOwnerIp = goIp,
                            summary = "Wi-Fi P2P Group connected (Group Owner $goIp)"
                        )
                        onCandidateIpDiscovered(goIp)
                    }
                }
            }
        }
    }

    private fun hasNearbyWifiPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
