package com.example.printing

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Android Local Wi-Fi / Wi-Fi Direct / Ethernet Network Binder.
 *
 * ROOT-CAUSE FIX FOR HP SMART TANK 580-590 & WI-FI DIRECT PRINTERS (e.g., 192.168.223.1):
 * When an Android phone connects to a printer's Wi-Fi Direct hotspot, that Wi-Fi network has
 * NO internet access. Android's ConnectivityManager keeps Cellular Mobile Data as the default
 * network. Any plain Socket() or default OkHttpClient() routes packets to 192.168.223.1 out
 * over Cellular Data instead of Wi-Fi, causing "No IPP (631) or Raw Socket (9100) responded"
 * and 0% stalled transfers.
 *
 * This engine:
 * 1. Locates the active TRANSPORT_WIFI (or TRANSPORT_ETHERNET) Network explicitly, even when
 *    NET_CAPABILITY_VALIDATED / NET_CAPABILITY_INTERNET is absent (Wi-Fi Direct APs!).
 * 2. Binds OkHttpClient and TCP Sockets directly to that Network's SocketFactory so every
 *    packet reaches the printer over local Wi-Fi / Wi-Fi Direct without disabling Mobile Data.
 * 3. Reads real LinkProperties (local IPv4, gateway IP, subnet) to detect Wi-Fi Direct printer
 *    gateways dynamically without hardcoding printer IPs.
 * 4. Configures HTTP/1.1 + local-LAN self-signed TLS trust ONLY for private/link-local IPPS
 *    printer endpoints (RFC1918 / 169.254.x.x / .local).
 */
class WifiNetworkBinder(private val context: Context? = null) {

    data class LocalNetworkSnapshot(
        val hasWifiNetwork: Boolean,
        val hasEthernetNetwork: Boolean,
        val isCellularDefault: Boolean,
        val wifiHasInternet: Boolean,
        val localIpv4: String?,
        val gatewayIpv4: String?,
        val wifiSubnetPrefix: String?,
        val wifiDirectDetected: Boolean,
        val activeTransportLabel: String
    )

    private val connectivityManager: ConnectivityManager? =
        context?.applicationContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val wifiManager: WifiManager? =
        context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    /**
     * Finds the best local network for reaching a specific target IP (matching subnet first,
     * then Wi-Fi Direct / unvalidated Wi-Fi, then any Wi-Fi or Ethernet network).
     */
    @Suppress("DEPRECATION")
    fun findBestLocalNetwork(targetIp: String? = null): Network? {
        if (targetIp == "127.0.0.1" || targetIp.equals("localhost", ignoreCase = true) || targetIp == "::1") {
            return null
        }
        val cm = connectivityManager ?: return null
        val networks = runCatching { cm.allNetworks }.getOrNull().orEmpty()
        if (networks.isEmpty()) return null

        val targetPrefix = targetIp?.let { extractSlash24(it) }

        var matchedSubnetNetwork: Network? = null
        var unvalidatedWifiNetwork: Network? = null
        var anyWifiNetwork: Network? = null
        var ethernetNetwork: Network? = null

        for (net in networks) {
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: continue
            val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val isEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!isWifi && !isEthernet) continue

            val linkProps = runCatching { cm.getLinkProperties(net) }.getOrNull()
            val ipv4Addresses = linkProps?.linkAddresses
                ?.mapNotNull { it.address as? Inet4Address }
                ?.map { it.hostAddress.orEmpty() }
                .orEmpty()

            if (targetPrefix != null && ipv4Addresses.any { extractSlash24(it) == targetPrefix }) {
                matchedSubnetNetwork = net
                break
            }

            if (isWifi) {
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    unvalidatedWifiNetwork = net
                }
                if (anyWifiNetwork == null) anyWifiNetwork = net
            } else if (isEthernet && ethernetNetwork == null) {
                ethernetNetwork = net
            }
        }

        // If target is a Wi-Fi Direct subnet (192.168.223.x or 192.168.49.x), prefer unvalidated Wi-Fi
        val isWifiDirectTarget = targetIp != null &&
            (targetIp.startsWith("192.168.223.") || targetIp.startsWith("192.168.49.") || targetIp.startsWith("169.254."))

        return matchedSubnetNetwork
            ?: if (isWifiDirectTarget) (unvalidatedWifiNetwork ?: anyWifiNetwork ?: ethernetNetwork)
            else (anyWifiNetwork ?: ethernetNetwork ?: unvalidatedWifiNetwork)
    }

    /**
     * Captures live local Wi-Fi / Ethernet / Cellular routing diagnostics.
     */
    @Suppress("DEPRECATION")
    fun inspectLocalNetwork(): LocalNetworkSnapshot {
        val cm = connectivityManager
        val activeNet = runCatching { cm?.activeNetwork }.getOrNull()
        val activeCaps = activeNet?.let { runCatching { cm?.getNetworkCapabilities(it) }.getOrNull() }
        val isCellularDefault = activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

        val localNet = findBestLocalNetwork(null)
        val localCaps = localNet?.let { runCatching { cm?.getNetworkCapabilities(it) }.getOrNull() }
        val hasWifi = localCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val hasEth = localCaps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val wifiHasInternet = localCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

        val linkProps = localNet?.let { runCatching { cm?.getLinkProperties(it) }.getOrNull() }
        var localIpv4 = linkProps?.linkAddresses
            ?.mapNotNull { it.address as? Inet4Address }
            ?.firstOrNull { !it.isLoopbackAddress }
            ?.hostAddress

        var gatewayIpv4 = linkProps?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway?.hostAddress
            ?: linkProps?.routes
                ?.mapNotNull { it.gateway as? Inet4Address }
                ?.firstOrNull { !it.isAnyLocalAddress && !it.isLoopbackAddress }
                ?.hostAddress

        // Secondary fallback via WifiManager DhcpInfo when LinkProperties omits gateway on some OEMs
        if (gatewayIpv4.isNullOrBlank()) {
            runCatching {
                val dhcp = wifiManager?.dhcpInfo
                if (dhcp != null && dhcp.gateway != 0) {
                    gatewayIpv4 = intToIpv4(dhcp.gateway)
                }
                if (localIpv4.isNullOrBlank() && dhcp != null && dhcp.ipAddress != 0) {
                    localIpv4 = intToIpv4(dhcp.ipAddress)
                }
            }
        }

        // Fallback via NetworkInterface scan (catches p2p0 / wlan0 Wi-Fi Direct interfaces)
        if (localIpv4.isNullOrBlank()) {
            localIpv4 = findLocalInterfaceIpv4()
        }

        val prefix = localIpv4?.let { extractSlash24(it) }
        val isWifiDirect = (localIpv4?.startsWith("192.168.223.") == true) ||
            (localIpv4?.startsWith("192.168.49.") == true) ||
            (gatewayIpv4 == "192.168.223.1") ||
            (gatewayIpv4 == "192.168.49.1") ||
            (hasWifi && !wifiHasInternet && !gatewayIpv4.isNullOrBlank())

        val transportLabel = when {
            isWifiDirect -> "Wi-Fi Direct (No-Internet Local AP)"
            hasWifi -> "Wi-Fi Local Network"
            hasEth -> "Ethernet Local Network"
            isCellularDefault -> "Cellular Only (No Local Wi-Fi)"
            else -> "No Active Local Network"
        }

        return LocalNetworkSnapshot(
            hasWifiNetwork = hasWifi || localIpv4 != null,
            hasEthernetNetwork = hasEth,
            isCellularDefault = isCellularDefault,
            wifiHasInternet = wifiHasInternet,
            localIpv4 = localIpv4,
            gatewayIpv4 = gatewayIpv4,
            wifiSubnetPrefix = prefix,
            wifiDirectDetected = isWifiDirect,
            activeTransportLabel = transportLabel
        )
    }

    /**
     * Collects candidate local gateway / Wi-Fi Direct peer IPs dynamically from current interfaces.
     * Never invents unrelated hardcoded IPs — only returns gateways actually present on active interfaces.
     */
    fun getActiveDirectGatewayCandidates(): List<String> {
        val candidates = linkedSetOf<String>()
        val snap = inspectLocalNetwork()
        snap.gatewayIpv4?.takeIf { isPrivateOrLinkLocalIp(it) }?.let { candidates.add(it) }

        // Check active Wi-Fi / P2P network interfaces (e.g., wlan0 on 192.168.223.x -> .1, p2p0 on 192.168.49.x -> .1)
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.223.") || ip.startsWith("192.168.49.")) {
                            val prefix = extractSlash24(ip)
                            if (prefix != null) candidates.add("$prefix.1")
                        }
                    }
                }
            }
        }
        return candidates.toList()
    }

    /**
     * Opens a TCP Socket explicitly bound to the active Wi-Fi / Wi-Fi Direct / Ethernet Network.
     */
    fun createConnectedSocket(host: String, port: Int, timeoutMs: Int = 3500): Socket {
        val net = findBestLocalNetwork(host)
        val socket: Socket = if (net != null) {
            runCatching { net.socketFactory.createSocket() }.getOrElse { Socket() }
        } else {
            Socket()
        }
        try {
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            return socket
        } catch (firstErr: Exception) {
            runCatching { socket.close() }
            // If bound socket failed and we used a specific Network, try default route once (e.g., VPN/USB tethering)
            if (net != null) {
                val fallback = Socket()
                try {
                    fallback.connect(InetSocketAddress(host, port), timeoutMs)
                    return fallback
                } catch (_: Exception) {
                    runCatching { fallback.close() }
                }
            }
            throw firstErr
        }
    }

    /**
     * Quick non-blocking TCP port reachability test routed over the Wi-Fi bound SocketFactory.
     */
    fun isPortReachable(host: String, port: Int, timeoutMs: Int = 2000): Boolean {
        return runCatching {
            createConnectedSocket(host, port, timeoutMs).use { true }
        }.getOrDefault(false)
    }

    /**
     * Builds an OkHttpClient bound to the local Wi-Fi / Wi-Fi Direct network, forced to HTTP/1.1
     * (for HP/AirPrint/Mopria IPP firmware compatibility) and supporting local printer self-signed
     * TLS certificates for IPPS (port 631 / 443) strictly on private/link-local hosts.
     */
    fun buildPrinterHttpClient(
        targetHost: String,
        connectTimeoutSec: Int = 8,
        readTimeoutSec: Int = 25,
        writeTimeoutSec: Int = 60,
        allowLocalSelfSignedTls: Boolean = true
    ): OkHttpClient {
        val net = findBestLocalNetwork(targetHost)
        val baseSocketFactory: SocketFactory = net?.socketFactory ?: SocketFactory.getDefault()

        val builder = OkHttpClient.Builder()
            .socketFactory(baseSocketFactory)
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(connectTimeoutSec.toLong(), TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec.toLong(), TimeUnit.SECONDS)
            .writeTimeout(writeTimeoutSec.toLong(), TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)

        if (net != null) {
            builder.dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    runCatching { net.getAllByName(hostname).toList() }
                        .getOrElse { Dns.SYSTEM.lookup(hostname) }
            })
        }

        if (allowLocalSelfSignedTls && isPrivateOrLinkLocalHost(targetHost)) {
            val trustManager = createLocalPrinterTrustManager()
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
            }
            // Wrap SSLSocketFactory so TLS sockets STILL go through the Wi-Fi bound SocketFactory!
            val boundSslFactory = BoundSSLSocketFactory(sslContext.socketFactory, baseSocketFactory)
            builder.sslSocketFactory(boundSslFactory, trustManager)
            builder.hostnameVerifier(HostnameVerifier { hostname, _ ->
                isPrivateOrLinkLocalHost(hostname)
            })
        }

        return builder.build()
    }

    /**
     * Ensures TLS sockets created by SSLSocketFactory are layered on top of a TCP socket created
     * by the Wi-Fi-bound Android Network.socketFactory (otherwise SSLSocketFactory bypasses Wi-Fi binding!).
     */
    private class BoundSSLSocketFactory(
        private val delegate: SSLSocketFactory,
        private val tcpFactory: SocketFactory
    ) : SSLSocketFactory() {
        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket =
            delegate.createSocket(s, host, port, autoClose)

        override fun createSocket(): Socket = delegate.createSocket()

        override fun createSocket(host: String, port: Int): Socket {
            val tcp = tcpFactory.createSocket(host, port)
            return delegate.createSocket(tcp, host, port, true)
        }

        override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket {
            val tcp = tcpFactory.createSocket(host, port, localHost, localPort)
            return delegate.createSocket(tcp, host, port, true)
        }

        override fun createSocket(host: InetAddress, port: Int): Socket {
            val tcp = tcpFactory.createSocket(host, port)
            return delegate.createSocket(tcp, host.hostAddress, port, true)
        }

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress?, localPort: Int): Socket {
            val tcp = tcpFactory.createSocket(address, port, localAddress, localPort)
            return delegate.createSocket(tcp, address.hostAddress, port, true)
        }
    }

    private fun createLocalPrinterTrustManager(): X509TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun findLocalInterfaceIpv4(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var fallback: String? = null
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (nif.name.startsWith("wlan") || nif.name.startsWith("p2p")) return ip
                        if (fallback == null && isPrivateOrLinkLocalIp(ip)) fallback = ip
                    }
                }
            }
            fallback
        }.getOrNull()
    }

    companion object {
        fun extractSlash24(ip: String): String? {
            val parts = ip.trim().split(".")
            if (parts.size != 4) return null
            return "${parts[0]}.${parts[1]}.${parts[2]}"
        }

        fun intToIpv4(ip: Int): String {
            return "${ip and 0xFF}.${(ip shr 8) and 0xFF}.${(ip shr 16) and 0xFF}.${(ip shr 24) and 0xFF}"
        }

        fun isPrivateOrLinkLocalIp(ip: String): Boolean {
            val clean = ip.trim()
            return clean.startsWith("192.168.") ||
                clean.startsWith("10.") ||
                clean.startsWith("169.254.") ||
                clean.startsWith("127.") ||
                Regex("^172\\.(1[6-9]|2[0-9]|3[0-1])\\.").containsMatchIn(clean)
        }

        fun isPrivateOrLinkLocalHost(host: String): Boolean {
            val h = host.trim().lowercase()
            return isPrivateOrLinkLocalIp(h) || h.endsWith(".local") || h == "localhost"
        }
    }
}
