package tv.cleanyour.macos.platform

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MacPathsTest {
    @Test
    fun pathsFollowMacLayoutUnderUserHome() {
        val old = System.getProperty("user.home")
        val home = File(System.getProperty("java.io.tmpdir"), "cyt-mac-paths-${System.nanoTime()}")
        System.setProperty("user.home", home.absolutePath)
        try {
            assertEquals(File(home, "Library/Application Support/Clean Your TV"), MacPaths.appSupport)
            assertEquals(File(home, "Library/Caches/Clean Your TV"), MacPaths.caches)
            assertEquals(File(MacPaths.appSupport, "v1"), MacPaths.data)
        } finally {
            System.setProperty("user.home", old)
        }
    }

    @Test
    fun fileStoreCreatesPrivateAppSupport() {
        val old = System.getProperty("user.home")
        val home = File(System.getProperty("java.io.tmpdir"), "cyt-mac-store-${System.nanoTime()}")
        System.setProperty("user.home", home.absolutePath)
        try {
            val dir = MacPaths.data
            dir.mkdirs()
            val store = FileStore(dir)
            runBlocking {
                store.write("tv.json", "{\"ok\":true}".toByteArray())
                val back = store.read("tv.json") { String(it) }
                assertEquals("{\"ok\":true}", back)
            }
            val file = File(dir, "tv.json")
            assertTrue(file.exists())
        } finally {
            System.setProperty("user.home", old)
        }
    }
}
