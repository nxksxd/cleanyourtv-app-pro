package tv.cleanyour.macos.platform

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.cleanyour.core.discovery.Discovery
import tv.cleanyour.core.discovery.DiscoveryEvent
import tv.cleanyour.core.discovery.DiscoverySource
import tv.cleanyour.core.discovery.FoundTv
import tv.cleanyour.core.discovery.ServiceRef

/** macOS DNS-SD discovery (JmDNS) for the same services as Android's NsdDiscovery. */
class MacDiscovery : Discovery {
    private val mutableNetwork = MutableStateFlow(currentNetwork())
    override fun network(): StateFlow<DiscoveryEvent.NetworkState> = mutableNetwork.asStateFlow()

    override fun discover(): Flow<DiscoveryEvent> = callbackFlow {
        // Local Network privacy on modern macOS can block multicast for an ad-hoc app even when the
        // TV is on the same Wi-Fi. Keep jmDNS for names, but always run a plain TCP probe of port
        // 5555 over the local /24 so a TV with debugging on is still found.
        // JmDNS.create() without an address picks an arbitrary interface on a Mac (anpi/bridge
        // often come first), so mDNS never sees the TV. Bind the local LAN address explicitly.
        val lan = localAddresses().firstOrNull()
        val jmdns = runCatching { if (lan != null) JmDNS.create(lan, "CleanYourTV") else JmDNS.create() }.getOrNull()
        val byHost = LinkedHashMap<String, FoundTv>()
        var closed = false
        trySend(mutableNetwork.value)

        fun publish(tv: FoundTv, isNew: Boolean) {
            trySend(if (isNew) DiscoveryEvent.Found(tv) else DiscoveryEvent.Updated(tv))
        }

        fun handle(serviceInfo: ServiceInfo, source: DiscoverySource) {
            val host = serviceInfo.inet4Addresses.filterIsInstance<Inet4Address>()
                .mapNotNull { it.hostAddress }
                .firstOrNull { !OwnAddresses.isOwn(it) } ?: return
            fun attr(key: String): String? = runCatching { serviceInfo.getPropertyString(key) }.getOrNull()?.takeIf { it.isNotBlank() }
            val old = byHost[host]
            val ref = ServiceRef(serviceInfo.name ?: serviceInfo.server ?: host, host, serviceInfo.port)
            val tv = FoundTv(
                host = host,
                friendlyName = attr("fn") ?: old?.friendlyName ?: serviceInfo.name?.takeIf { source == DiscoverySource.ANDROID_TV_REMOTE },
                model = attr("md") ?: old?.model,
                sources = (old?.sources.orEmpty() + source),
                port5555Open = old?.port5555Open,
                pairingService = if (source == DiscoverySource.ADB_TLS_PAIRING) ref else old?.pairingService,
                connectService = if (source == DiscoverySource.ADB_TLS_CONNECT) ref else old?.connectService,
                lastSeenMs = System.currentTimeMillis(),
            )
            byHost[host] = tv
            publish(tv, old == null)
            if (old?.port5555Open == null) {
                launch {
                    val open = probe5555(host)
                    if (!closed) {
                        val cur = byHost[host]
                        if (cur != null) {
                            val updated = cur.copy(port5555Open = open)
                            byHost[host] = updated
                            publish(updated, false)
                        }
                    }
                }
            }
        }

        val listeners = ArrayList<Pair<String, ServiceListener>>()
        if (jmdns != null) {
            for ((type, source) in SERVICES) {
                val listener = object : ServiceListener {
                    override fun serviceAdded(event: ServiceEvent) {
                        launch {
                            runCatching { jmdns.getServiceInfo(type, event.name, true, 3000) }
                                .getOrNull()?.let { handle(it, source) }
                        }
                    }
                    override fun serviceRemoved(event: ServiceEvent) {
                        val gone = byHost.entries.firstOrNull { it.value.friendlyName == event.name }?.key
                        if (gone != null) {
                            byHost.remove(gone)
                            trySend(DiscoveryEvent.Lost(gone))
                        }
                    }
                    override fun serviceResolved(event: ServiceEvent) {
                        event.info?.let { handle(it, source) }
                    }
                }
                runCatching { jmdns.addServiceListener(type, listener) }
                listeners += type to listener
            }
        }

        val scanJob = launch(Dispatchers.IO) {
            while (isActive && !closed) {
                val own = OwnAddresses.current()
                for (prefix in localNetworkPrefixes()) {
                    (1..254).map { "$prefix.$it" }
                        .filterNot { it in own || it.startsWith("127.") || it == "0.0.0.0" }
                        .chunked(32)
                        .forEach { batch ->
                            if (closed) return@launch
                            val hits = coroutineScope {
                                batch.map { host -> async { host to probe5555(host, 400) } }.awaitAll()
                            }
                            for ((host, open) in hits) {
                                if (open && !closed && byHost[host] == null) {
                                    val tv = FoundTv(
                                        host = host,
                                        friendlyName = null,
                                        model = null,
                                        sources = setOf(DiscoverySource.ADB_MDNS),
                                        port5555Open = true,
                                        pairingService = null,
                                        connectService = null,
                                        lastSeenMs = System.currentTimeMillis(),
                                    )
                                    byHost[host] = tv
                                    publish(tv, true)
                                }
                            }
                        }
                }
                delay(15_000)
            }
        }
        awaitClose {
            closed = true
            scanJob.cancel()
            listeners.forEach { (type, l) -> if (jmdns != null) runCatching { jmdns.removeServiceListener(type, l) } }
            if (jmdns != null) runCatching { jmdns.close() }
        }
    }

    override suspend fun probe5555(host: String, timeoutMs: Long): Boolean {
        if (!IPV4.matches(host)) return false
        return withContext(Dispatchers.IO) {
            runCatching { Socket().use { it.connect(InetSocketAddress(host, 5555), timeoutMs.toInt()); true } }.getOrDefault(false)
        }
    }

    private fun currentNetwork(): DiscoveryEvent.NetworkState = runCatching {
        val prefix = localNetworkPrefixes().firstOrNull()
        DiscoveryEvent.NetworkState(prefix != null, prefix?.let { "$it.0/24" })
    }.getOrDefault(DiscoveryEvent.NetworkState(false, null))

    // Private IPv4 /24 prefixes of real LAN interfaces (Wi-Fi/Ethernet); skip utun/awdl/llw so
    // a VPN or AirDrop link does not turn into a 254-address scan.
    private fun localAddresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .filterNot { n ->
                val n0 = n.name.lowercase()
                n0.startsWith("utun") || n0.startsWith("awdl") || n0.startsWith("llw") || n0.startsWith("anpi")
            }
            .flatMap { runCatching { it.inetAddresses.toList() }.getOrDefault(emptyList()) }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
    }.getOrDefault(emptyList())

    private fun localNetworkPrefixes(): List<String> =
        localAddresses().mapNotNull { a -> a.hostAddress?.split('.')?.takeIf { it.size == 4 }?.let { "${it[0]}.${it[1]}.${it[2]}" } }.distinct()

    companion object {
        private val IPV4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
        val SERVICES = listOf(
            "_androidtvremote2._tcp.local." to DiscoverySource.ANDROID_TV_REMOTE,
            "_googlecast._tcp.local." to DiscoverySource.GOOGLE_CAST,
            "_adb._tcp.local." to DiscoverySource.ADB_MDNS,
            "_adb-tls-pairing._tcp.local." to DiscoverySource.ADB_TLS_PAIRING,
            "_adb-tls-connect._tcp.local." to DiscoverySource.ADB_TLS_CONNECT,
        )
    }
}

object OwnAddresses {
    fun current(): Set<String> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .flatMap { runCatching { it.inetAddresses.toList() }.getOrDefault(emptyList()) }
            .filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }.toSet()
    }.getOrDefault(emptySet())

    fun isOwn(host: String, own: Set<String> = current()): Boolean =
        host in own || host.startsWith("127.") || host == "0.0.0.0"
}

private fun Map<String, FoundTv>.getOrNull(key: String): FoundTv? = this[key]
