package tv.cleanyour.ui.design

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

/**
 * The language the app itself speaks, picked in App settings. Stored in its own preferences so the
 * Application and every Activity can read it synchronously before the first screen is built. An
 * empty tag follows the phone's own language. Only the translations the app actually ships are
 * offered, so a pick can never land on English by accident.
 */
object AppLanguage {
    const val PREFS = "cyt_language"
    const val KEY = "language"
    const val SYSTEM = ""

    /** Native names, so a reader can find their language whatever the current UI language is. */
    val choices: List<Pair<String, String>> = listOf("ru" to "Русский", "en" to "English")
    private val supported: Set<String> = choices.map { it.first }.toSet()

    fun tag(context: Context): String {
        val value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, SYSTEM).orEmpty().trim()
        return if (value in supported) value else SYSTEM
    }

    fun set(context: Context, tag: String) {
        val value = tag.trim().let { if (it in supported) it else SYSTEM }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, value).apply()
    }

    /** The locale the app shows itself in: the picked language, or the phone's when none is picked. */
    fun locale(context: Context): Locale {
        val tag = tag(context)
        val loc = if (tag.isEmpty()) Resources.getSystem().configuration.locales[0] else Locale.forLanguageTag(tag)
        CytLanguage.locale = loc
        return loc
    }

    /**
     * A Context with the picked language applied to its resources, for the app-level readers
     * (ResourceFlowCopy, AppGraph) that do not go through an Activity. The phone's own language
     * comes from Resources.getSystem(), so switching back from a picked language does not inherit
     * an old override.
     */
    fun context(base: Context): Context {
        val tag = tag(base)
        if (tag.isEmpty()) return base
        val locale = Locale.forLanguageTag(tag)
        CytLanguage.locale = locale
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    /** Base for an Activity: the phone's own language unless a language was picked. */
    fun wrap(base: Context): Context {
        val tag = tag(base)
        if (tag.isEmpty()) {
            CytLanguage.locale = Resources.getSystem().configuration.locales[0]
            return base
        }
        return context(base)
    }
}
