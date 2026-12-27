package tv.cleanyour.ui.design

import java.util.Locale

/** The locale the app currently shows, kept in step with AppLanguage (which wraps Activities). */
object CytLanguage {
    @Volatile var locale: Locale = Locale.getDefault()
}

/** Russian copy for English strings that come from the planner/spec tables (names, descriptions,
 *  group titles, narration). Static UI copy lives in strings.xml; this only covers model text. */
fun cytText(text: String): String = if (CytLanguage.locale.language == "ru") CytRu.text(text) else text
