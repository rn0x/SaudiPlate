package com.saudiplate.alpr.camera

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.saudiplate.alpr.data.local.SourceKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Discovers cameras on every local network the phone is joined to.
 *
 * The phone is often connected to a camera hotspot *and* a normal Wi-Fi/cellular
 * network. Android keeps the latter as the default route, so a plain socket
 * cannot reach the camera. Each probe therefore uses a client bound to the
 * network whose subnet contains the host.
 *
 * The scan understands the Novatek/AZDOME HTTP API (`?custom=1&cmd=2019`),
 * ordinary snapshot/MJPEG endpoints, and RTSP cameras. Results are emitted as
 * soon as they are found so the UI can add a camera while the rest of the
 * network is still being scanned.
 */
@Singleton
class CameraDiscovery @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class Discovered(
        val name: String,
        val kind: SourceKind,
        val url: String,
    )

    private data class Target(val host: String, val network: Network?)

    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(450, TimeUnit.MILLISECONDS)
        .readTimeout(900, TimeUnit.MILLISECONDS)
        .callTimeout(1_300, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val snapshotPaths = listOf(
        "/snapshot.jpg",
        "/image/jpeg",
        "/cgi-bin/snapshot.cgi",
        "/ISAPI/Streaming/Channels/101/picture",
        "/onvif-http/snapshot",
        "/video",
        "/mjpeg",
        "/stream",
    )

    /**
     * Scans all local Wi-Fi/Ethernet subnets. [onFound] is called for every new
     * camera immediately (before the whole scan finishes) and [onProgress] is
     * called with a short Arabic status message.
     */
    suspend fun discover(
        onProgress: (String) -> Unit = {},
        onFound: suspend (Discovered) -> Unit = {},
    ): List<Discovered> {
        val results = mutableListOf<Discovered>()
        val lock = Mutex()

        suspend fun emit(camera: Discovered) {
            val added = lock.withLock {
                if (results.any { it.url == camera.url }) {
                    false
                } else {
                    results.add(camera)
                    true
                }
            }
            if (added) onFound(camera)
        }

        onProgress("جارٍ فحص الشبكة المحلية…")
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val active = manager?.activeNetwork
        val targets = localTargets(manager, active)
        if (targets.isEmpty()) {
            onProgress("لا توجد شبكة محلية متاحة")
            return emptyList()
        }

        val total = targets.size
        val clients = ConcurrentHashMap<Network?, OkHttpClient>()
        val semaphore = Semaphore(SCAN_CONCURRENCY)
        val completed = AtomicInteger()

        coroutineScope {
            // NSD runs alongside the subnet scan; most dash-cams ignore it, but
            // it costs nothing and catches UPnP/ONVIF cameras.
            val nsd = async(Dispatchers.IO) { discoverNsd() }

            targets.map { target ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        try {
                            val client = clients.getOrPut(target.network) {
                                if (target.network != null) {
                                    CameraNetwork.client(target.network, baseClient)
                                } else {
                                    CameraNetwork.client(context, target.host, baseClient)
                                }
                            }
                            probeHost(target, client)?.let { emit(it) }
                        } catch (_: Throwable) {
                            // A single unreachable host must not abort the scan.
                        } finally {
                            val done = completed.incrementAndGet()
                            if (done % 48 == 0) {
                                onProgress("تم فحص $done من $total عنوان…")
                            }
                        }
                    }
                }
            }.awaitAll()

            for (endpoint in nsd.await()) {
                try {
                    if (endpoint.rtsp) {
                        emit(
                            Discovered(
                                name = "كاميرا RTSP ${endpoint.host}",
                                kind = SourceKind.RTSP,
                                url = "rtsp://${formatUrlHost(endpoint.host)}:${endpoint.port}/",
                            ),
                        )
                    } else {
                        probeHost(
                            Target(endpoint.host, null),
                            CameraNetwork.client(context, endpoint.host, baseClient),
                        )?.let { emit(it) }
                    }
                } catch (_: Throwable) {
                }
            }
        }

        onProgress(
            if (results.isEmpty()) {
                "لم يتم العثور على كاميرات متاحة على الشبكة"
            } else {
                "تم العثور على ${results.size} كاميرا"
            },
        )
        return lock.withLock { results.toList() }
    }

    private suspend fun probeHost(target: Target, client: OkHttpClient): Discovered? {
        val host = target.host
        val isIpv6 = host.contains(':')
        val ports = openPorts(host, target.network)
        if (ports.isEmpty()) return null

        // Novatek / AZDOME dash cams return the exact live-view URL here.
        if (80 in ports) {
            probeNovatek(target)?.let { return it }
        }

        // HTTP snapshot/MJPEG probing uses OkHttp URLs; IPv6 link-local zone
        // IDs are not portable in those URLs, so IPv6 relies on Novatek/RTSP.
        if (!isIpv6) {
            for (port in ports) {
                if (port !in HTTP_PORTS) continue
                val prefix = if (port == 80) "http://$host" else "http://$host:$port"
                for (path in snapshotPaths) {
                    val url = "$prefix$path"
                    val kind = probe(url, client) ?: continue
                    return Discovered(
                        name = "كاميرا $host",
                        kind = kind,
                        url = url,
                    )
                }
            }
        }

        val rtspPorts = ports.filter { it in RTSP_PORTS }
        if (rtspPorts.isNotEmpty()) {
            return probeRtsp(host, rtspPorts, target.network)
        }
        return null
    }

    private suspend fun probeNovatek(target: Target): Discovered? =
        withContext(Dispatchers.IO) {
            val host = target.host
            val socket = Socket()
            try {
                if (target.network != null) {
                    target.network.bindSocket(socket)
                } else {
                    CameraNetwork.bindSocket(context, host, socket)
                }
                socket.connect(InetSocketAddress(host.replace("%25", "%"), 80), 1_200)
                socket.soTimeout = 1_200
                val hostHeader = if (host.contains(':')) {
                    "[${host.substringBefore('%')}]"
                } else {
                    host
                }
                val request = buildString {
                    append("GET /?custom=1&cmd=2019 HTTP/1.1\r\n")
                    append("Host: $hostHeader\r\n")
                    append("User-Agent: SaudiPlate/1.0\r\n")
                    append("Accept: */*\r\n")
                    append("Connection: close\r\n\r\n")
                }
                socket.getOutputStream().use { out ->
                    out.write(request.toByteArray(Charsets.US_ASCII))
                    out.flush()
                }
                val body = socket.getInputStream().readLimited(64 * 1024) ?: return@withContext null
                val match = Regex(
                    """<(MovieLiveViewLink|PhotoLiveViewLink)>(.*?)</\1>""",
                    RegexOption.DOT_MATCHES_ALL,
                ).find(body) ?: return@withContext null
                val raw = match.groupValues[2].trim()
                    .removePrefix("<![CDATA[")
                    .removeSuffix("]]>")
                    .replace("&amp;", "&")
                    .trim()
                if (raw.isBlank()) return@withContext null
                val kind = if (raw.startsWith("rtsp://", true)) {
                    SourceKind.RTSP
                } else {
                    SourceKind.MJPEG
                }

                val liveUrl = when {
                    kind == SourceKind.RTSP && host.contains(':') -> {
                        // The camera often returns an IPv4 URL. Rebuild it on
                        // the IPv6 address that actually answered.
                        val path = raw.substringAfter("://").substringAfter('/', "")
                        "rtsp://${formatUrlHost(host)}/$path"
                    }
                    kind == SourceKind.RTSP && raw.contains("xxx.mov", true) -> {
                        val originHost = runCatching { java.net.URI(raw).host }.getOrNull()
                        if (originHost != null) "rtsp://$originHost/" else raw
                    }
                    else -> raw
                }
                Discovered(
                    name = "AZDOME / كاميرا $host",
                    kind = kind,
                    url = liveUrl,
                )
            } catch (_: Throwable) {
                null
            } finally {
                try {
                    socket.close()
                } catch (_: Throwable) {
                }
            }
        }

    private fun java.io.InputStream.readLimited(limit: Int): String? {
        val buffer = ByteArray(8 * 1024)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < limit) {
            val read = try {
                read(buffer)
            } catch (_: Throwable) {
                -1
            }
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        if (total == 0) return null
        return out.toString("UTF-8")
    }

    private fun formatUrlHost(host: String): String =
        if (host.contains(':')) "[${host.replace("%", "%25")}]" else host

    private suspend fun probeRtsp(
        host: String,
        ports: List<Int>,
        network: Network?,
    ): Discovered? = withContext(Dispatchers.IO) {
        for (port in ports) {
            val socket = Socket()
            try {
                if (network != null) {
                    network.bindSocket(socket)
                } else {
                    CameraNetwork.bindSocket(context, host, socket)
                }
                socket.connect(InetSocketAddress(host.replace("%25", "%"), port), 650)
                return@withContext Discovered(
                    name = "كاميرا RTSP $host",
                    kind = SourceKind.RTSP,
                    url = "rtsp://${formatUrlHost(host)}:$port/",
                )
            } catch (_: Throwable) {
                // Try the next open RTSP port.
            } finally {
                try {
                    socket.close()
                } catch (_: Throwable) {
                }
            }
        }
        null
    }

    /**
     * A quick TCP pre-check. Without it every dead host would cost several
     * HTTP timeouts (8 paths x 3 ports), which made a /24 scan take minutes.
     */
    private suspend fun openPorts(host: String, network: Network?): List<Int> =
        coroutineScope {
            PROBE_PORTS.map { port ->
                async(Dispatchers.IO) { port to portOpen(host, port, network) }
            }.awaitAll()
                .filter { it.second }
                .map { it.first }
        }

    private suspend fun portOpen(host: String, port: Int, network: Network?): Boolean =
        withContext(Dispatchers.IO) {
            val socket = Socket()
            try {
                if (network != null) {
                    network.bindSocket(socket)
                } else {
                    CameraNetwork.bindSocket(context, host, socket)
                }
                socket.connect(InetSocketAddress(host.replace("%25", "%"), port), PORT_TIMEOUT_MS)
                true
            } catch (_: Throwable) {
                false
            } finally {
                try {
                    socket.close()
                } catch (_: Throwable) {
                }
            }
        }

    private suspend fun probe(url: String, client: OkHttpClient): SourceKind? =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "SaudiPlate/1.0")
                    .header("Accept", "multipart/x-mixed-replace,image/jpeg,*/*")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    val type = response.header("Content-Type")?.lowercase().orEmpty()
                    val kind = when {
                        type.contains("multipart") -> SourceKind.MJPEG
                        type.contains("image") -> SourceKind.SNAPSHOT
                        else -> null
                    }
                    if (kind == null) return@withContext null
                    // Read a prefix so a server that returns a content type but
                    // no actual frame is rejected.
                    response.body?.byteStream()?.let { stream ->
                        val buffer = ByteArray(1024)
                        val read = stream.read(buffer)
                        if (read <= 0) return@withContext null
                        if (kind == SourceKind.SNAPSHOT) {
                            val jpeg = read >= 2 &&
                                (buffer[0].toInt() and 0xFF) == 0xFF &&
                                (buffer[1].toInt() and 0xFF) == 0xD8
                            if (!jpeg) return@withContext null
                        }
                    }
                    kind
                }
            } catch (_: Throwable) {
                null
            }
        }

    private suspend fun discoverNsd(): List<Endpoint> {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return emptyList()
        val endpoints = java.util.Collections.synchronizedList(mutableListOf<Endpoint>())
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()

        fun start(type: String, rtsp: Boolean) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    try {
                        nsd.resolveService(
                            serviceInfo,
                            object : NsdManager.ResolveListener {
                                override fun onResolveFailed(
                                    serviceInfo: NsdServiceInfo,
                                    errorCode: Int,
                                ) = Unit

                                override fun onServiceResolved(info: NsdServiceInfo) {
                                    val host = info.host?.hostAddress ?: return
                                    endpoints.add(Endpoint(host, info.port, rtsp))
                                }
                            },
                        )
                    } catch (_: Throwable) {
                    }
                }
            }
            listeners.add(listener)
            try {
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
            } catch (_: Throwable) {
            }
        }

        start("_http._tcp", rtsp = false)
        start("_rtsp._tcp", rtsp = true)

        try {
            withTimeoutOrNull(3_200) {
                suspendCancellableCoroutine<Unit> { continuation ->
                    continuation.invokeOnCancellation {
                        for (listener in listeners) {
                            try {
                                nsd.stopServiceDiscovery(listener)
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
            }
        } finally {
            for (listener in listeners) {
                try {
                    nsd.stopServiceDiscovery(listener)
                } catch (_: Throwable) {
                }
            }
        }
        return endpoints.toList()
    }

    /**
     * Builds the probe list. Camera-hotspot networks (the non-default Wi-Fi) go
     * first, and each network's gateway plus common camera IPs are probed
     * before the rest of the subnet, so a dash-cam is usually found in the
     * first second instead of after the full scan.
     */
    private fun localTargets(
        manager: ConnectivityManager?,
        active: Network?,
    ): List<Target> {
        if (manager == null) return emptyList()
        val networks = try {
            manager.allNetworks.filter { network ->
                val caps = manager.getNetworkCapabilities(network) ?: return@filter false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            }
        } catch (_: Throwable) {
            return emptyList()
        }
        // The camera hotspot is normally the non-default Wi-Fi network.
        val ordered = networks.sortedBy { if (it == active) 1 else 0 }
        val prefixes = mutableListOf<Pair<String, Network>>()
        val ipv6Targets = mutableListOf<Target>()

        for (network in ordered) {
            val properties = try {
                manager.getLinkProperties(network)
            } catch (_: Throwable) {
                null
            } ?: continue
            val interfaceName = properties.interfaceName
            for (link in properties.linkAddresses) {
                val address = link.address
                if (address is Inet4Address) {
                    val parts = address.hostAddress?.split('.') ?: continue
                    if (parts.size == 4) {
                        prefixes.add("${parts[0]}.${parts[1]}.${parts[2]}" to network)
                    }
                }
            }
            // On a camera hotspot the AP itself is the IPv6 default gateway.
            for (route in properties.routes) {
                val gateway = route.gateway
                if (gateway is Inet6Address && !gateway.isAnyLocalAddress) {
                    ipv6Targets.add(Target(scopedHost(gateway, interfaceName), network))
                }
            }
            for (dns in properties.dnsServers) {
                if (dns is Inet6Address) {
                    ipv6Targets.add(Target(scopedHost(dns, interfaceName), network))
                }
            }
        }

        // Many embedded cameras derive their link-local IPv6 address from the
        // Wi-Fi MAC (EUI-64). When the camera AP is the primary Wi-Fi this
        // finds it even if IPv4 DHCP did not complete.
        val bssid = runCatching { wifiManager()?.connectionInfo?.bssid }.getOrNull()
        val eui64 = bssid?.let(::bssidToLinkLocal)
        if (eui64 != null) {
            for (network in ordered) {
                val interfaceName = try {
                    manager.getLinkProperties(network)?.interfaceName
                } catch (_: Throwable) {
                    null
                } ?: continue
                ipv6Targets.add(Target("$eui64%$interfaceName", network))
            }
        }

        val result = LinkedHashSet<Target>()
        // IPv6 candidates first: gateway, DNS, and the AP's EUI-64 address.
        result.addAll(ipv6Targets)
        // Pass 1: gateway and common fixed camera addresses on every network.
        for ((prefix, network) in prefixes) {
            for (last in PRIORITY_HOSTS) {
                result.add(Target("$prefix.$last", network))
            }
        }
        // Pass 2: the rest of each /24.
        for ((prefix, network) in prefixes) {
            for (last in 1..254) {
                result.add(Target("$prefix.$last", network))
            }
        }
        return result.toList()
    }

    private fun scopedHost(address: Inet6Address, interfaceName: String?): String {
        val base = address.hostAddress?.substringBefore('%') ?: return ""
        if (!address.isLinkLocalAddress) return base
        val scope = interfaceName ?: address.scopeId
            .takeIf { it > 0 }
            ?.let { index ->
                runCatching { NetworkInterface.getByIndex(index)?.name }.getOrNull()
            }
        return if (scope.isNullOrBlank()) base else "$base%$scope"
    }

    @Suppress("DEPRECATION")
    private fun wifiManager(): WifiManager? =
        context.getSystemService(WifiManager::class.java)

    private fun bssidToLinkLocal(bssid: String): String? {
        if (bssid.isBlank() || bssid == "02:00:00:00:00:00") return null
        val bytes = bssid.split(':').mapNotNull { it.toIntOrNull(16) }
        if (bytes.size != 6) return null
        val eui = intArrayOf(
            bytes[0] xor 0x02,
            bytes[1],
            bytes[2],
            0xFF,
            0xFE,
            bytes[3],
            bytes[4],
            bytes[5],
        )
        val hex = eui.joinToString("") { "%02x".format(it) }
        return "fe80::${hex.substring(0, 4)}:${hex.substring(4, 8)}:" +
            "${hex.substring(8, 12)}:${hex.substring(12, 16)}"
    }

    private data class Endpoint(val host: String, val port: Int, val rtsp: Boolean)

    private companion object {
        const val SCAN_CONCURRENCY = 160
        const val PORT_TIMEOUT_MS = 260
        val PROBE_PORTS = listOf(80, 8080, 554, 8554)
        val HTTP_PORTS = setOf(80, 8080)
        val RTSP_PORTS = setOf(554, 8554)
        val PRIORITY_HOSTS = listOf(1, 254, 100, 101, 108, 10, 20, 30, 50, 200)
    }
}
