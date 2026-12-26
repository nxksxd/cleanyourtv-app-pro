package tv.cleanyour.macos.platform

import org.junit.Assert.assertTrue
import org.junit.Test

class BundledAssetsTest {
    @Test
    fun seedIndexIsPackagedWithTheDesktopPlatform() {
        val seed = BundledAssets.seedIndex()
        assertTrue(seed.index.isNotEmpty())
        assertTrue(seed.indexSig.isNotEmpty())
        assertTrue(seed.keys.isNotEmpty())
        assertTrue(seed.keysSig.isNotEmpty())
    }
}
