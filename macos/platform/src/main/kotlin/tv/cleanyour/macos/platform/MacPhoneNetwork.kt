package tv.cleanyour.macos.platform

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.net.Inet4Address
import java.net.NetworkInterface
import tv.cleanyour.core.flows.PhoneNetwork
import tv.cleanyour.core.flows.PhoneNetworkFacts
import tv.cleanyour.core.flows.PrivateDns
import tv.cleanyour.core.flows.Transport

/** How this Mac is connected, for "Copy connection details"; only kinds and booleans, no names. */
class MacPhoneNetwork : PhoneNetwork {
    override fun facts(): PhoneNetworkFacts = runCatching {
        val hasIpv4 = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .any { it is Inet4Address }
        if (!hasIpv4) PhoneNetworkFacts.UNKNOWN
        else PhoneNetworkFacts(setOf(Transport.WIFI, Transport.ETHERNET), vpn = false, privateDns = PrivateDns.UNKNOWN, wifiIpv4 = true)
    }.getOrDefault(PhoneNetworkFacts.UNKNOWN)
}

/** Standard macOS application-support and cache roots. */
object MacPaths {
    val appSupport: File get() = File(System.getProperty("user.home"), "Library/Application Support/Clean Your TV")
    val caches: File get() = File(System.getProperty("user.home"), "Library/Caches/Clean Your TV")
    val data: File get() = File(appSupport, "v1")
    private val privateDir = PosixFilePermissions.fromString("rwx------")

    /** Creates the application folders with owner-only access; fails if that cannot be guaranteed. */
    fun ensurePrivate() {
        for (dir in listOf(appSupport, data, caches)) {
            if (!dir.isDirectory && !dir.mkdirs()) error("cannot create $dir")
            runCatching { Files.setPosixFilePermissions(dir.toPath(), privateDir) }
        }
    }
}
