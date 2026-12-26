package tv.cleanyour.ui.design

import java.util.Locale
import java.util.prefs.Preferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The app language, stored in macOS preferences and read synchronously before the first screen. */
object AppLanguage {
    const val PREFS = "cyt_language"
    const val KEY = "language"
    const val SYSTEM = ""
    val choices: List<Pair<String, String>> = listOf("ru" to "Русский", "en" to "English")
    private val supported = choices.map { it.first }.toSet()
    private val prefs = Preferences.userRoot().node("tv/cleanyour/app")
    private val mutable = MutableStateFlow(prefs.get(KEY, SYSTEM).takeIf { it in supported } ?: SYSTEM)
    val tagFlow: StateFlow<String> = mutable.asStateFlow()

    fun tag(context: Any? = null): String = mutable.value
    fun set(context: Any? = null, tag: String) {
        val value = tag.trim().let { if (it in supported) it else SYSTEM }
        mutable.value = value
        runCatching { prefs.put(KEY, value); prefs.flush() }
    }
    fun locale(context: Any? = null): Locale = localeFor(mutable.value)
    fun localeFor(tag: String): Locale =
        if (tag.isEmpty()) Locale.getDefault() else Locale.forLanguageTag(tag)
    fun context(base: Any? = null): Any? = base
    fun wrap(base: Any? = null): Any? = base
}
