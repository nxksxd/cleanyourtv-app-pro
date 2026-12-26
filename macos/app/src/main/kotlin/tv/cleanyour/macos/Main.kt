package tv.cleanyour.macos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import tv.cleanyour.core.flows.resolveStart
import tv.cleanyour.macos.res.LocalDesktopLocale
import tv.cleanyour.ui.design.AppLanguage
import tv.cleanyour.ui.design.theme.CytTheme

@androidx.compose.runtime.Composable
fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateDesktop() = collectAsState()

fun main() = application {
    val window = rememberWindowState(width = 560.dp, height = 920.dp)
    val graph = remember { DesktopGraph() }
    Window(
        onCloseRequest = { graph.close(); exitApplication() },
        title = "Clean Your TV",
        state = window,
    ) {
        var start by remember { mutableStateOf<Dest?>(null) }
        LaunchedEffect(Unit) {
            graph.tvs.load()
            start = desktopStartKey(resolveStart(graph.tvs.tvs.value, graph.seams.journal))
        }
        val tag by AppLanguage.tagFlow.collectAsState()
        val locale = remember(tag) { AppLanguage.localeFor(tag) }
        CytTheme(darkTheme = true) {
            CompositionLocalProvider(LocalDesktopLocale provides locale) {
                val s = start
                if (s == null) Box(Modifier.fillMaxSize().background(CytTheme.colors.bg))
                else DesktopRoot(graph, s, onExit = ::exitApplication)
            }
        }
    }
}
