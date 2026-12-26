package tv.cleanyour.macos.platform

import tv.cleanyour.core.registry.DiskBlobStore
import tv.cleanyour.core.registry.IndexBundle
import tv.cleanyour.core.registry.PartialStore
import tv.cleanyour.core.store.BlobStore
import java.io.File
import java.io.InputStream

// The BlobStore on macOS: verified downloads in ~/Library/Caches/Clean Your TV/artifacts,
// bundled assets copied into ~/Library/Application Support/Clean Your TV/bundled.
class FileBlobStore private constructor(private val disk: DiskBlobStore) : BlobStore by disk, PartialStore by disk {
    constructor(cacheDir: File, filesDir: File, capBytes: Long = DiskBlobStore.DEFAULT_CAP_BYTES) : this(
        DiskBlobStore(
            dir = File(cacheDir, "artifacts"),
            bundledDir = File(filesDir, "bundled"),
            bundledSource = { name -> BundledAssets.open(name) },
            capBytes = capBytes,
        ),
    )

    fun cachedBytes(): Long = disk.cachedBytes()
    suspend fun clear() = disk.clear()
}

// Files shipped in android/platform/src/main/assets/bundled are copied into the macOS app resources.
object BundledAssets {
    fun open(name: String): InputStream? = BundledAssets::class.java.getResourceAsStream("/bundled/$name")

    fun seedIndex(): IndexBundle {
        fun read(name: String): ByteArray = open(name)?.use { it.readBytes() } ?: error("missing bundled $name")
        return IndexBundle(read("index.json"), read("index.json.minisig"), read("keys.json"), read("keys.json.minisig"))
    }
}
