package com.saudiplate.alpr.camera

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Android keeps the "internet" Wi-Fi/cellular as the default network even when
 * the phone is also joined to a camera's Wi-Fi hotspot. A normal socket then
 * leaves through the wrong interface and the camera appears unreachable.
 *
 * This helper picks the network whose subnet contains the camera host and binds
 * both the socket and DNS lookup to that network. It also lets the RTSP preview
 * temporarily bind the process while ExoPlayer is open.
 */
object CameraNetwork {
    fun hostOf(url: String): String? {
        return try {
            val uri = URI(url)
            val host = uri.host ?: uri.authority?.substringBefore(':')
            host?.removeSurrounding("[", "]")?.replace("%25", "%")
        } catch (_: Throwable) {
            url.substringAfter("://", "")
                .substringBefore('/')
                .substringBefore(':')
                .replace("%25", "%")
                .takeIf { it.isNotBlank() }
        }
    }

    fun networkFor(context: Context, host: String?): Network? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val target = resolve(host)
        if (target != null) {
            for (network in manager.allNetworks) {
                val properties = manager.getLinkProperties(network) ?: continue
                for (link in properties.linkAddresses) {
                    val local = link.address
                    val matches = when {
                        local is Inet4Address && target is Inet4Address ->
                            sameSubnetV4(local, target, link.prefixLength)
                        local is Inet6Address && target is Inet6Address ->
                            sameSubnetV6(local, target, link.prefixLength)
                        else -> false
                    }
                    if (matches) {
                        // Link-local IPv6 (fe80::/64) is shared by every Wi-Fi
                        // interface, so use the zone/interface name when present.
                        if (target is Inet6Address && target.isLinkLocalAddress) {
                            val scopeIndex = target.scopeId
                            val ifName = properties.interfaceName
                            if (scopeIndex > 0 && !ifName.isNullOrBlank()) {
                                val scopeName = runCatching {
                                    NetworkInterface.getByIndex(scopeIndex)?.name
                                }.getOrNull()
                                if (scopeName == ifName) return network
                            }
                        } else {
                            return network
                        }
                    }
                }
            }
        }
        val active = manager.activeNetwork
        val wifi = manager.allNetworks.filter { network ->
            manager.getNetworkCapabilities(network)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        // The camera hotspot is normally the non-default Wi-Fi network.
        return wifi.firstOrNull { it != active } ?: wifi.firstOrNull()
    }

    fun client(context: Context, urlOrHost: String, base: OkHttpClient? = null): OkHttpClient {
        val host = if (urlOrHost.contains("://")) hostOf(urlOrHost) else urlOrHost
        val network = networkFor(context, host) ?: return base ?: defaultClient()
        return client(network, base)
    }

    fun client(network: Network, base: OkHttpClient? = null): OkHttpClient {
        val factory = object : SocketFactory() {
            @Throws(IOException::class)
            override fun createSocket(): Socket = Socket().also { network.bindSocket(it) }

            @Throws(IOException::class)
            override fun createSocket(host: String?, port: Int): Socket =
                Socket().also {
                    network.bindSocket(it)
                    it.connect(InetSocketAddress(host, port))
                }

            @Throws(IOException::class)
            override fun createSocket(
                host: String?,
                port: Int,
                localHost: InetAddress?,
                localPort: Int,
            ): Socket = Socket().also {
                network.bindSocket(it)
                it.bind(InetSocketAddress(localHost, localPort))
                it.connect(InetSocketAddress(host, port))
            }

            @Throws(IOException::class)
            override fun createSocket(host: InetAddress?, port: Int): Socket =
                Socket().also {
                    network.bindSocket(it)
                    it.connect(InetSocketAddress(host, port))
                }

            @Throws(IOException::class)
            override fun createSocket(
                address: InetAddress?,
                port: Int,
                localAddress: InetAddress?,
                localPort: Int,
            ): Socket = Socket().also {
                network.bindSocket(it)
                it.bind(InetSocketAddress(localAddress, localPort))
                it.connect(InetSocketAddress(address, port))
            }
        }
        return (base ?: defaultClient()).newBuilder()
            .socketFactory(factory)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    network.getAllByName(hostname).toList()
            })
            .build()
    }

    fun bindSocket(context: Context, host: String, socket: Socket): Boolean {
        val network = networkFor(context, host) ?: return false
        return try {
            network.bindSocket(socket)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Binds the whole process to the camera network for ExoPlayer/RTSP, which
     * creates its own sockets. Call [unbindProcess] when the preview closes.
     */
    fun bindProcess(context: Context, urlOrHost: String): Network? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val host = if (urlOrHost.contains("://")) hostOf(urlOrHost) else urlOrHost
        val network = networkFor(context, host) ?: return null
        return if (manager.bindProcessToNetwork(network)) network else null
    }

    fun unbindProcess(context: Context) {
        context.getSystemService(ConnectivityManager::class.java)?.bindProcessToNetwork(null)
    }

    private fun resolve(host: String?): InetAddress? {
        if (host.isNullOrBlank()) return null
        return try {
            InetAddress.getByName(host.replace("%25", "%"))
        } catch (_: Throwable) {
            null
        }
    }

    private fun sameSubnetV4(a: Inet4Address, b: Inet4Address, prefix: Int): Boolean {
        if (prefix <= 0) return true
        val mask = -1 shl (32 - prefix)
        return (toInt(a) and mask) == (toInt(b) and mask)
    }

    private fun sameSubnetV6(a: Inet6Address, b: Inet6Address, prefix: Int): Boolean {
        if (prefix <= 0) return true
        val left = a.address
        val right = b.address
        val fullBytes = (prefix / 8).coerceAtMost(minOf(left.size, right.size))
        for (index in 0 until fullBytes) {
            if (left[index] != right[index]) return false
        }
        val remaining = prefix % 8
        if (remaining > 0 && fullBytes < left.size && fullBytes < right.size) {
            val mask = (0xFF shl (8 - remaining)) and 0xFF
            if ((left[fullBytes].toInt() and mask) != (right[fullBytes].toInt() and mask)) {
                return false
            }
        }
        return true
    }

    private fun toInt(address: Inet4Address): Int =
        address.address.fold(0) { value, byte -> (value shl 8) or (byte.toInt() and 0xFF) }

    private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
}
