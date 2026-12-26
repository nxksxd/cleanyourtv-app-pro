package tv.cleanyour.macos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.cleanyour.core.flows.AppConfirm
import tv.cleanyour.core.flows.DoorPhase
import tv.cleanyour.core.flows.IssueRoute
import tv.cleanyour.core.flows.ManageEffect
import tv.cleanyour.core.flows.ProblemReports
import tv.cleanyour.core.flows.Reach
import tv.cleanyour.core.flows.ReportContext
import tv.cleanyour.core.flows.ReportKind
import tv.cleanyour.core.flows.SetupEffect
import tv.cleanyour.core.flows.SetupStart
import tv.cleanyour.core.flows.SetupState
import tv.cleanyour.core.flows.SnackKind
import tv.cleanyour.core.flows.StartDestination
import tv.cleanyour.core.flows.TvWriter
import tv.cleanyour.core.flows.tvIdOrNull
import tv.cleanyour.core.model.PlanId
import tv.cleanyour.core.model.TvId
import tv.cleanyour.feature.backup.RestoreScreen
import tv.cleanyour.feature.connect.ConnectFlow
import tv.cleanyour.feature.connect.isConnectState
import tv.cleanyour.feature.launcher.HomeScreen
import tv.cleanyour.feature.manage.AppSettingsScreen
import tv.cleanyour.feature.manage.DebugStepSheet
import tv.cleanyour.feature.manage.DetailsUi
import tv.cleanyour.feature.manage.LeftoversScreen
import tv.cleanyour.feature.manage.ManageScreen
import tv.cleanyour.feature.manage.OpenWriteSheet
import tv.cleanyour.feature.manage.ReportScreen
import tv.cleanyour.feature.manage.SwitchedOffScreen
import tv.cleanyour.feature.manage.TvSettingsScreen
import tv.cleanyour.feature.manage.reachCase
import tv.cleanyour.feature.modules.ModulesFlow
import tv.cleanyour.feature.setup.SetupFlow
import tv.cleanyour.app.CytLog
import tv.cleanyour.app.ResourceFlowCopy
import tv.cleanyour.macos.res.formatMessage
import tv.cleanyour.ui.design.AppLanguage
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.FileOutputStream
import java.net.URI

sealed interface Dest {
    data class Setup(val tvId: String? = null, val planId: String? = null) : Dest
    data class Manage(val tvId: String? = null) : Dest
    data class SwitchedOff(val tvId: String) : Dest
    data class Leftovers(val tvId: String) : Dest
    data class Home(val tvId: String, val again: Boolean = false) : Dest
    data class Modules(val tvId: String) : Dest
    data class Restore(val tvId: String) : Dest
    data class TvSettings(val tvId: String) : Dest
    data object AppSettings : Dest
    data class Report(val kind: String, val tvId: String? = null) : Dest
}

fun desktopStartKey(d: StartDestination): Dest = when (d) {
    StartDestination.Welcome -> Dest.Setup()
    is StartDestination.ResumeRun -> Dest.Setup(d.tvId.value, d.planId.value)
    is StartDestination.ContinueSetup -> Dest.Setup(d.tvId.value)
    is StartDestination.Manage -> Dest.Manage(d.tvId.value)
}

internal fun desktopRoute(stack: MutableList<Dest>, route: String, noTvs: Boolean, addOns: Boolean = true): Boolean {
    val parts = route.split('/')
    val id = parts.getOrNull(1)
    val dest: Dest? = when (parts[0]) {
        "manage" -> Dest.Manage(id)
        "returning" -> { stack.add(Dest.Manage(null)); return true }
        "setup" -> Dest.Setup(id)
        "resume" -> id?.let { t -> parts.getOrNull(2)?.let { p -> Dest.Setup(t, p) } }
        "modules" -> if (addOns) id?.let { Dest.Modules(it) } else null
        "home" -> if (parts.getOrNull(1) != null) Dest.Home(parts[1], again = parts.getOrNull(2) == "again") else null
        "switchedoff" -> id?.let { Dest.SwitchedOff(it) }
        "leftovers" -> id?.let { Dest.Leftovers(it) }
        "restore" -> id?.let { Dest.Restore(it) }
        "tvsettings" -> id?.let { Dest.TvSettings(it) }
        "appsettings" -> Dest.AppSettings
        "report" -> id?.let { k -> ReportKind.of(k) }?.let { k -> if (k != ReportKind.PROBLEM && parts.getOrNull(2) == null) null else Dest.Report(k.key, parts.getOrNull(2)) }
        "back" -> return if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
        else -> null
    }
    when {
        route == "home" || route == "welcome" -> { stack.clear(); stack.add(if (noTvs) Dest.Setup() else Dest.Manage(null)) }
        dest is Dest.Manage -> { stack.clear(); stack.add(dest) }
        dest != null -> stack.add(dest)
    }
    return true
}

fun copyText(text: String, label: String = "commands") {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

private fun openUrl(url: String): Boolean =
    runCatching { Desktop.getDesktop().browse(URI(url)) }.isSuccess

fun saveBundleDialog(name: String, onFile: (File) -> Unit) {
    val dialog = FileDialog(null as Frame?, "Save backup", FileDialog.SAVE)
    dialog.file = name
    dialog.isVisible = true
    val file = dialog.file?.let { File(dialog.directory, it) }
    dialog.dispose()
    if (file != null) onFile(file)
}

private fun pickPhotoDialog(onPicked: (String) -> Unit) {
    val dialog = FileDialog(null as Frame?, "Choose a photo", FileDialog.LOAD)
    dialog.setFilenameFilter { _, name ->
        val n = name.lowercase()
        n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")
    }
    dialog.isVisible = true
    val file = dialog.file?.let { File(dialog.directory, it) }
    dialog.dispose()
    if (file != null) onPicked(file.absolutePath)
}

@Composable
fun DesktopRoot(graph: DesktopGraph, start: Dest, onExit: () -> Unit) {
    val stack = remember { mutableStateListOf<Dest>(start) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val photoPicker = remember { tv.cleanyour.ui.design.component.PhotoPicker { cb -> pickPhotoDialog(cb) } }

    fun go(route: String) {
        IssueRoute.parse(route)?.let { (tvId, report) ->
            scope.launch {
                val r = withContext(Dispatchers.IO) { ProblemReports.build(graph.manageDeps, tvId, report) }
                copyText(r.full, "report")
                if (!openUrl(r.link.url)) go(tvId?.let { "report/problem/${it.value}" } ?: "report/problem")
            }
            return
        }
        if (!desktopRoute(stack, route, noTvs = graph.tvs.tvs.value.isEmpty(), addOns = graph.store.rules.addOns)) onExit()
    }

    fun share(text: String) { copyText(text, "report") }

    var details by remember { mutableStateOf(DetailsUi()) }
    fun collectDetails(andShare: Boolean) {
        if (details.busy) return
        details = DetailsUi(busy = true)
        scope.launch {
            val text = runCatching { withContext(Dispatchers.IO) { graph.manageDeps.connectionDetails() } }
                .onFailure { CytLog.w("connection details not made", it) }.getOrNull()
            if (text != null) {
                copyText(text, "connection details")
                if (andShare) share(text)
            }
            details = DetailsUi(copied = text != null)
        }
    }

    suspend fun onSetupEffect(e: SetupEffect) = when (e) {
        SetupEffect.HapticLight, SetupEffect.HapticDouble, SetupEffect.HapticFirm -> {}
        SetupEffect.RequestCredential -> {}
        is SetupEffect.Share -> share(e.text)
        is SetupEffect.Navigate -> go(e.key)
        is SetupEffect.Notify -> tv.cleanyour.macos.platform.MacSystem.notify("Clean Your TV", e.text)
        SetupEffect.RequestNotificationPermission -> {}
    }

    suspend fun onManageEffect(e: ManageEffect, onDocument: (String) -> Unit = {}, onUndo: (ManageEffect.Snackbar) -> Unit = {}) {
        when (e) {
            is ManageEffect.Navigate -> go(e.key)
            is ManageEffect.Share -> share(e.text)
            is ManageEffect.OpenUrl -> openUrl(e.url)
            is ManageEffect.Copy -> copyText(e.text, "report")
            ManageEffect.HapticLight, ManageEffect.HapticDouble -> {}
            is ManageEffect.CreateDocument -> onDocument(e.suggestedName)
            is ManageEffect.Snackbar -> {
                val (id, args) = SnackText.of(e)
                val r = snack.showSnackbar(ResourceFlowCopy.format(id, args), actionLabel = if (e.undo) ResourceFlowCopy.format(tv.cleanyour.feature.manage.R.string.action_undo, emptyMap()) else null)
                if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) onUndo(e)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        val dest = stack.lastOrNull()
        when (dest) {
            is Dest.Setup -> {
                val startSpec = when {
                    dest.planId != null && dest.tvId != null -> SetupStart.Resume(TvId(dest.tvId), PlanId(dest.planId))
                    dest.tvId != null -> SetupStart.Continue(TvId(dest.tvId))
                    else -> SetupStart.Fresh
                }
                val key = "setup:${dest.tvId}:${dest.planId}"
                val m = remember(dest, key) { graph.setup(scope, startSpec) }
                val state by m.state.collectAsStateDesktop()
                val extras by m.extras.collectAsStateDesktop()
                LaunchedEffect(m) { m.effects.collect { onSetupEffect(it) } }
                if (isConnectState(state)) ConnectFlow(state, extras, m, onReturning = { go("returning") }, onCopyError = { copyText(it, "error") })
                else SetupFlow(state, extras, m, onCopyCommands = { copyText(it) }, onRoute = { go(it) }, photos = photoPicker,
                    onOpenUrl = { url -> scope.launch { onManageEffect(ManageEffect.OpenUrl(url)) } })
            }
            is Dest.Manage -> {
                val key = "manage:${dest.tvId}"
                val m = remember(dest, key) { graph.manage(scope, dest.tvId?.let(::TvId)) }
                val state by m.state.collectAsStateDesktop()
                LaunchedEffect(m) { m.effects.collect { onManageEffect(it) } }
                ManageScreen(state, m::dispatch)
            }
            is Dest.SwitchedOff -> {
                val m = remember(dest) { graph.switchedOff(scope, TvId(dest.tvId)) }
                val state by m.state.collectAsStateDesktop()
                LaunchedEffect(m) {
                    m.effects.collect { e -> onManageEffect(e, onUndo = { s -> s.pkg?.let { m.dispatch(tv.cleanyour.core.flows.SwitchedOffIntent.Undo(it)) } }) }
                }
                SwitchedOffScreen(state, m::dispatch, onBack = { go("back") })
            }
            is Dest.Leftovers -> {
                val m = remember(dest) { graph.leftovers(scope, TvId(dest.tvId)) }
                val state by m.state.collectAsStateDesktop()
                LaunchedEffect(m) { m.effects.collect { onManageEffect(it) } }
                LeftoversScreen(state, m::dispatch, onBack = { go("back") })
            }
            is Dest.Home -> {
                val m = remember(dest) { graph.homeScreen(scope, TvId(dest.tvId), dest.again) }
                val state by m.state.collectAsStateDesktop()
                LaunchedEffect(m) { m.effects.collect { onManageEffect(it) } }
                HomeScreen(state, m::dispatch, onBack = { go("back") }, photos = photoPicker, onReport = { lead ->
                    go(IssueRoute.of(TvId(dest.tvId), ReportContext("Home screen", ReportContext.named(lead, state.tvName), "HOME_BLOCKED_${state.notOnTv?.reason ?: "NONE"}")))
                }, onOpenUrl = { url -> scope.launch { onManageEffect(ManageEffect.OpenUrl(url)) } })
            }
            is Dest.Modules -> {
                val m = remember(dest) { graph.modules(scope, TvId(dest.tvId)) }
                val state by m.state.collectAsStateDesktop()
                LaunchedEffect(m) { m.effects.collect { onManageEffect(it) } }
                ModulesFlow(state, m::dispatch, onBack = { go("back") }, onOpenUrl = { url -> scope.launch { onManageEffect(ManageEffect.OpenUrl(url)) } })
            }
            is Dest.Restore -> {
                val m = remember(dest) { graph.restorePoint(scope, TvId(dest.tvId)) }
                val state by m.state.collectAsStateDesktop()
                LaunchedEffect(m) {
                    m.effects.collect { e ->
                        onManageEffect(e, onDocument = { name ->
                            saveBundleDialog(name) { file ->
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) {
                                            FileOutputStream(file).use { out -> m.writeBundle(out) }
                                        }
                                    }.onFailure { CytLog.w("backup export failed", it) }
                                }
                            }
                        })
                    }
                }
                RestoreScreen(state, m::dispatch, onBack = { go("back") })
            }
            is Dest.TvSettings -> {
                val m = remember(dest) { graph.tvSettings(scope, TvId(dest.tvId)) }
                val state by m.state.collectAsStateDesktop()
                LaunchedEffect(m) { m.effects.collect { onManageEffect(it) } }
                TvSettingsScreen(state, m::dispatch, onBack = { go("back") })
            }
            is Dest.Report -> {
                val kind = ReportKind.of(dest.kind) ?: ReportKind.PROBLEM
                val m = remember(dest) { graph.report(scope, kind, dest.tvId?.let(::TvId)) }
                val state by m.state.collectAsStateDesktop()
                LaunchedEffect(m) { m.effects.collect { onManageEffect(it) } }
                ReportScreen(state, m::dispatch, onBack = { go("back") })
            }
            Dest.AppSettings -> {
                val m = remember { graph.appSettings(scope) }
                val state by m.state.collectAsStateDesktop()
                LaunchedEffect(m) { m.effects.collect { onManageEffect(it) } }
                AppSettingsScreen(state, m::dispatch, onBack = { go("back") },
                    onOpenRelease = { graph.store.releasePage?.let { url -> scope.launch { onManageEffect(ManageEffect.OpenUrl(url)) } } },
                    details = details, onDetails = { collectDetails(it) })
            }
            null -> onExit()
        }
        val open by graph.manageDeps.openWrites.current.collectAsStateDesktop()
        open?.let { w ->
            OpenWriteSheet(w,
                onAction = { a -> graph.scope.launch { TvWriter(graph.manageDeps).resolveOpen(w.tvId, a) } },
                onOpenSetup = { graph.manageDeps.openWrites.dismiss(); go("resume/${w.tvId.value}/${w.planId.value}") },
                onDismiss = { graph.manageDeps.openWrites.dismiss() },
                onReport = { title ->
                    graph.manageDeps.openWrites.dismiss()
                    go(IssueRoute.of(w.tvId, ReportContext("Manage", ReportContext.named(title, w.tvName), "${w.kind}_PAUSED_${w.reason}")))
                })
        }
        val reach by graph.access.reach.collectAsStateDesktop()
        val reachCheck by graph.access.check.collectAsStateDesktop()
        if (reach !is Reach.Idle) DebugStepSheet(reach, onCancel = { graph.access.cancelWaiting() }, check = reachCheck,
            onReport = { title ->
                val r = reach
                val tvId = r.tvIdOrNull()
                val name = graph.tvs.tvs.value.firstOrNull { it.id == tvId }?.nickname
                go(IssueRoute.of(tvId, ReportContext("Manage", ReportContext.named(title, name), reachCase(r), error = reachCheck.summary())))
            },
            details = details, onDetails = { collectDetails(it) },
            onAddress = { text -> reach.tvIdOrNull()?.let { graph.access.tryAddress(it, text) } ?: false })
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

object SnackText {
    fun of(e: ManageEffect.Snackbar): Pair<Int, Map<String, Any>> = when (e.kind) {
        tv.cleanyour.core.flows.SnackKind.PUT_BACK -> tv.cleanyour.feature.manage.R.string.switchedoff_snackbar to mapOf("name" to e.name)
        tv.cleanyour.core.flows.SnackKind.SWITCHED_OFF -> tv.cleanyour.feature.setup.R.string.customise_snackbar_off to mapOf("name" to e.name)
        tv.cleanyour.core.flows.SnackKind.HOME_SAVED -> tv.cleanyour.feature.launcher.R.string.home_snackbar_done to emptyMap()
        tv.cleanyour.core.flows.SnackKind.MODULE_REMOVED -> tv.cleanyour.feature.modules.R.string.modules_removed to mapOf("name" to e.name)
        tv.cleanyour.core.flows.SnackKind.EXPORT_SAVED -> tv.cleanyour.feature.backup.R.string.restore_export_saved to emptyMap()
        tv.cleanyour.core.flows.SnackKind.EXPORT_FAILED -> tv.cleanyour.feature.backup.R.string.restore_export_failed to emptyMap()
        tv.cleanyour.core.flows.SnackKind.FAILED -> tv.cleanyour.feature.setup.R.string.stop_step_failed_title to emptyMap()
        tv.cleanyour.core.flows.SnackKind.HOME_UPDATED -> tv.cleanyour.feature.launcher.R.string.home_update_done to mapOf("version" to e.name)
        tv.cleanyour.core.flows.SnackKind.KEPT_TV_INPUT -> tv.cleanyour.feature.setup.R.string.kept_tv_input to mapOf("name" to e.name)
        tv.cleanyour.core.flows.SnackKind.KEPT_ON -> tv.cleanyour.feature.setup.R.string.done_skipped to mapOf("name" to e.name)
        tv.cleanyour.core.flows.SnackKind.RUN_BUSY -> tv.cleanyour.feature.manage.R.string.tvsettings_forget_busy to emptyMap()
        tv.cleanyour.core.flows.SnackKind.RUN_BUSY_ANY -> tv.cleanyour.feature.manage.R.string.appsettings_delete_all_busy to mapOf("tv" to e.name)
    }
}
