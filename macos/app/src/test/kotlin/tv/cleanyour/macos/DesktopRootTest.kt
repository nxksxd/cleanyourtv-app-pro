package tv.cleanyour.macos

import androidx.compose.runtime.mutableStateListOf
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.cleanyour.macos.res.formatResource

class DesktopRootTest {
    @Test
    fun stringsAndPluralsComeFromTheBundledTables() {
        assertEquals("Оставить", formatResource(100000, Locale.forLanguageTag("ru"), emptyMap()))
        assertEquals("Keep it", formatResource(100000, Locale.ENGLISH, emptyMap()))
        assertTrue(formatResource(101309, Locale.forLanguageTag("ru"), mapOf("total" to 2, "done" to 1)).contains("1"))
    }

    @Test
    fun routeParsingKeepsTargetsAndBack() {
        val stack = mutableStateListOf<Dest>(Dest.Manage())
        assertTrue(desktopRoute(stack, "home/abc", noTvs = false))
        assertEquals(Dest.Home("abc"), stack.last())
        assertTrue(desktopRoute(stack, "appsettings", noTvs = false))
        assertEquals(Dest.AppSettings, stack.last())
        assertTrue(desktopRoute(stack, "back", noTvs = false))
        assertEquals(Dest.Home("abc"), stack.last())
        assertTrue(desktopRoute(stack, "welcome", noTvs = true))
        assertEquals(Dest.Setup(), stack.last())
    }
}
