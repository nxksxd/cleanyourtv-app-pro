package tv.cleanyour.macos.platform

import java.io.File
import tv.cleanyour.core.model.ApkInfo
import tv.cleanyour.core.model.BlobRef
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.Sha256
import tv.cleanyour.core.trust.ApkInspector
import net.dongliu.apk.parser.ApkFile
import java.io.FileInputStream
import java.security.MessageDigest

/** ApkInspector on macOS: SHA-256/size of the file, package/version/signer through apk-parser. */
class MacApkInspector : ApkInspector {
    override fun inspect(blob: BlobRef): ApkInfo? {
        val file = File(blob.path)
        if (!file.isFile) return null
        val (size, sha) = hash(file)
        return try {
            ApkFile(file).use { apk ->
                val meta = apk.apkMeta
                val pkg = meta.packageName?.let { runCatching { PackageName(it) }.getOrNull() } ?: return null
                val certs = apk.certificateMetaList.map { it.data }.distinctBy { it.contentHashCode() }
                if (certs.size != 1) return null
                val signer = Sha256(hex(MessageDigest.getInstance("SHA-256").digest(certs.single())))
                ApkInfo(pkg, meta.versionCode ?: 0L, meta.versionName ?: "", signer, sha, size, METHOD)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun hash(file: File): Pair<Long, Sha256> {
        val md = MessageDigest.getInstance("SHA-256")
        var n = 0L
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                n += r
                md.update(buf, 0, r)
            }
        }
        return n to Sha256(hex(md.digest()))
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    companion object {
        const val METHOD = "APK_PARSER"
    }
}
