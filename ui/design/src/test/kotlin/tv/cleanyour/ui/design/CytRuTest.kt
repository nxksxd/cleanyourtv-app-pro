package tv.cleanyour.ui.design

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class CytRuTest {
    private val oldLocale = Locale.getDefault()

    @After
    fun restore() {
        CytLanguage.locale = oldLocale
    }

    @Test
    fun translatesFactsGroupsAndNarration() {
        CytLanguage.locale = Locale.forLanguageTag("ru")
        assertEquals("Отслеживание и аналитика", cytText("Tracking and analytics"))
        assertEquals("Приложения, которые никто не просил", cytText("Apps nobody asked for"))
        assertEquals("Точка восстановления сохранена.", cytText("Restore point saved"))
        assertEquals("Показываю прогресс по телевизору", cytText("Showing the progress on the TV"))
        assertEquals("Настройка партнера Google", cytText("Google partner setup"))
        assertEquals("Отслеживает, какой партнер настроил телевизор", cytText("Tracks which partner set up the TV"))
        assertEquals("Выключаем Диспетчер печати", cytText("Switching off Print spooler"))
    }

    @Test
    fun leavesEnglishUntouched() {
        CytLanguage.locale = Locale.ENGLISH
        assertEquals("Tracking and analytics", cytText("Tracking and analytics"))
        assertEquals("Restore point saved", cytText("Restore point saved"))
    }
}
