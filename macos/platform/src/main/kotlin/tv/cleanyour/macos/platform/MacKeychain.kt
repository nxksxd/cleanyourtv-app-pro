package tv.cleanyour.macos.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.cleanyour.adb.wire.AdbProtocol
import tv.cleanyour.adb.wire.AdbPublicKeyCodec
import tv.cleanyour.adb.wire.AdbSignature
import tv.cleanyour.adb.wire.AdbSigner
import tv.cleanyour.adb.wire.AuthToken
import tv.cleanyour.adb.wire.KeyBacking
import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

/** Minimal Keychain seam so tests can use an in-memory backend and production uses macOS Keychain. */
interface KeychainStore {
    fun put(service: String, account: String, value: ByteArray)
    fun get(service: String, account: String): ByteArray?
    fun delete(service: String, account: String)
}

/** macOS login Keychain through /usr/bin/security; secrets travel on stdin, never in argv or files. */
class SecurityCliKeychain : KeychainStore {
    override fun put(service: String, account: String, value: ByteArray) {
        val secret = Base64.getEncoder().encodeToString(value)
        val command = "add-generic-password -U -a ${shell(account)} -s ${shell(service)} -w ${shell(secret)}\n"
        run(command, allowMissing = false)
    }

    override fun get(service: String, account: String): ByteArray? {
        val out = run("find-generic-password -a ${shell(account)} -s ${shell(service)} -w\n", allowMissing = true)
            ?: return null
        val b64 = out.trim().lineSequence().firstOrNull().orEmpty().trim()
        if (b64.isEmpty()) return null
        return runCatching { Base64.getDecoder().decode(b64) }.getOrNull()
    }

    override fun delete(service: String, account: String) {
        run("delete-generic-password -a ${shell(account)} -s ${shell(service)}\n", allowMissing = true)
    }

    private fun shell(value: String): String = '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"'

    private fun run(command: String, allowMissing: Boolean): String? {
        val proc = ProcessBuilder("/usr/bin/security", "-i")
            .redirectErrorStream(true)
            .start()
        proc.outputStream.bufferedWriter().use { it.write(command) }
        val out = proc.inputStream.bufferedReader().use { it.readText() }
        val code = proc.waitFor()
        if (code != 0) {
            if (allowMissing && (out.contains("could not be found") || out.contains("-25300"))) return null
            throw IllegalStateException("Keychain operation failed ($code)")
        }
        return out
    }
}

class MacAdbKeyStore(
    private val keychain: KeychainStore = SecurityCliKeychain(),
    private val service: String = "tv.cleanyour.adbkey",
    private val account: String = "rsa-v1",
) {
    fun loadOrCreate(): KeyPair {
        keychain.get(service, account)?.let { bytes ->
            runCatching {
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(bytes)) as RSAPrivateCrtKey
                val pub = kf.generatePublic(RSAPublicKeySpec(priv.modulus, priv.publicExponent)) as RSAPublicKey
                return KeyPair(pub, priv)
            }
        }
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(AdbPublicKeyCodec.KEY_BITS)
        val pair = gen.generateKeyPair()
        keychain.put(service, account, pair.private.encoded)
        return pair
    }

    fun reset() {
        keychain.delete(service, account)
    }
}

class MacAdbSigner(
    private val keys: MacAdbKeyStore,
    @Volatile private var pair: KeyPair,
) : AdbSigner {
    private val mutex = Mutex()

    override val publicKeyLine: String get() = AdbPublicKeyCodec.line(pair.public as RSAPublicKey)
    override val fingerprint: String get() = AdbPublicKeyCodec.fingerprint(pair.public as RSAPublicKey)
    override val backing: KeyBacking get() = KeyBacking.WRAPPED_SOFTWARE

    override suspend fun sign(token: AuthToken): ByteArray = withContext(Dispatchers.IO) {
        require(token.bytes.size == AdbProtocol.TOKEN_BYTES) { "adb tokens are 20 bytes" }
        AdbSignature.sign(pair.private as PrivateKey, token)
    }

    override suspend fun reset() {
        mutex.withLock {
            withContext(Dispatchers.IO) { keys.reset() }
            val next = withContext(Dispatchers.IO) { keys.loadOrCreate() }
            selfTest(next)
            pair = next
        }
    }

    private fun selfTest(p: KeyPair) {
        val token = ByteArray(AdbProtocol.TOKEN_BYTES).also { SecureRandom().nextBytes(it) }
        val sig = AdbSignature.sign(p.private, AuthToken(token))
        check(AdbSignature.verify(p.public as RSAPublicKey, token, sig)) { "ADB key self-test failed" }
    }

    companion object {
        suspend fun create(keys: MacAdbKeyStore = MacAdbKeyStore()): MacAdbSigner = withContext(Dispatchers.IO) {
            val pair = keys.loadOrCreate()
            val signer = MacAdbSigner(keys, pair)
            signer.selfTest(pair)
            signer
        }
    }
}
