package tv.cleanyour.macos

import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import tv.cleanyour.adb.session.AdbSessionManager
import tv.cleanyour.app.DeferredAdbSigner
import tv.cleanyour.app.InstallableOnlyFetcher
import tv.cleanyour.app.MacSignerKeyInfo
import tv.cleanyour.app.MaterializedThemeSource
import tv.cleanyour.app.Redactor
import tv.cleanyour.app.ResourceFlowCopy
import tv.cleanyour.app.Seams
import tv.cleanyour.app.Store
import tv.cleanyour.app.StorePorts
import tv.cleanyour.core.backup.DefaultTvRestoreFiles
import tv.cleanyour.core.backup.DocumentSnapshotStore
import tv.cleanyour.core.backup.PlainRestoreNote
import tv.cleanyour.core.backup.ZipRestoreBundleWriter
import tv.cleanyour.core.engine.DefaultEngine
import tv.cleanyour.core.engine.DocumentPlanStore
import tv.cleanyour.core.engine.Engine
import tv.cleanyour.core.engine.FileJournal
import tv.cleanyour.core.engine.FileOverlayTransport
import tv.cleanyour.core.flows.AppAbout
import tv.cleanyour.core.flows.AppForeground
import tv.cleanyour.core.flows.AppPrefs
import tv.cleanyour.core.flows.AppSettingsMachine
import tv.cleanyour.core.flows.CardAnswerDetector
import tv.cleanyour.core.flows.ConfigEncoder
import tv.cleanyour.core.flows.DockPicker
import tv.cleanyour.core.flows.DocumentTvRepository
import tv.cleanyour.core.flows.FlowLog
import tv.cleanyour.core.flows.GateKeeper
import tv.cleanyour.core.flows.HomeDecisions
import tv.cleanyour.core.flows.HomePrefs
import tv.cleanyour.core.flows.HomeScreenMachine
import tv.cleanyour.core.flows.LeftoversMachine
import tv.cleanyour.core.flows.ManageDeps
import tv.cleanyour.core.flows.ManageMachine
import tv.cleanyour.core.flows.ModulesMachine
import tv.cleanyour.core.flows.OpenWrites
import tv.cleanyour.core.flows.PlanRunner
import tv.cleanyour.core.flows.ReportKind
import tv.cleanyour.core.flows.ReportMachine
import tv.cleanyour.core.flows.RestorePointMachine
import tv.cleanyour.core.flows.RestorePointWriter
import tv.cleanyour.core.flows.RunLedger
import tv.cleanyour.core.flows.ScreenLock
import tv.cleanyour.core.flows.SecureIdGen
import tv.cleanyour.core.flows.SessionEnd
import tv.cleanyour.core.flows.SetupDeps
import tv.cleanyour.core.flows.SetupMachine
import tv.cleanyour.core.flows.SetupStart
import tv.cleanyour.core.flows.SharedDiscovery
import tv.cleanyour.core.flows.SwitchedOffMachine
import tv.cleanyour.core.flows.TvAccess
import tv.cleanyour.core.flows.TvSettingsMachine
import tv.cleanyour.core.model.TvId
import tv.cleanyour.core.ops.ConfigTransport
import tv.cleanyour.core.ops.OpRenderer
import tv.cleanyour.core.ops.ShellRenderer
import tv.cleanyour.core.planner.DefaultPlanner
import tv.cleanyour.core.probe.AdbProber
import tv.cleanyour.core.probe.Prober
import tv.cleanyour.core.registry.IndexBundle
import tv.cleanyour.core.registry.IndexRegistry
import tv.cleanyour.core.registry.ResumableArtifactFetcher
import tv.cleanyour.core.registry.UrlConnectionFetcher
import tv.cleanyour.core.spec.BundledFactsTable
import tv.cleanyour.core.spec.BundledProfileSource
import tv.cleanyour.core.spec.BundledThemeSource
import tv.cleanyour.core.store.Clock
import tv.cleanyour.core.trust.BundledCurtainPin
import tv.cleanyour.core.trust.BundledLauncherPin
import tv.cleanyour.core.trust.DownloadHosts
import tv.cleanyour.core.trust.PinnedCurtain
import tv.cleanyour.core.trust.PinnedLauncher
import tv.cleanyour.core.trust.TrustRoots
import tv.cleanyour.macos.platform.BundledAssets
import tv.cleanyour.macos.platform.FileBlobStore
import tv.cleanyour.macos.platform.FileStore
import tv.cleanyour.macos.platform.MacAdbSigner
import tv.cleanyour.macos.platform.MacApkInspector
import tv.cleanyour.macos.platform.MacCredentialGate
import tv.cleanyour.macos.platform.MacDiscovery
import tv.cleanyour.macos.platform.MacPaths
import tv.cleanyour.macos.platform.MacPhoneNetwork
import tv.cleanyour.macos.platform.PlainSocketFactory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import tv.cleanyour.app.CytLog
import tv.cleanyour.core.flows.OperationNotices
import tv.cleanyour.core.flows.planOrNull
import tv.cleanyour.macos.platform.MacSystem
import tv.cleanyour.app.LogDiagnostics
import java.util.concurrent.ConcurrentHashMap

class DesktopGraph(val appVersion: String = "0.4.8-macos.1", val store: StorePorts = Store) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val workScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val clock: Clock = object : Clock {
        override fun nowMs(): Long = System.currentTimeMillis()
        override fun monotonicMs(): Long = System.nanoTime() / 1_000_000
    }
    val zone: ZoneId = ZoneId.systemDefault()
    val idGen = SecureIdGen(clock)
    val dataDir: File = MacPaths.data
    val documents = FileStore(dataDir)
    val tvs = DocumentTvRepository(documents)
    val discovery = SharedDiscovery(MacDiscovery(), workScope)
    val credentialGate = MacCredentialGate(clock)
    val copy = ResourceFlowCopy()
    val foreground = AppForeground(false)
    val signer0: MacAdbSigner = runBlocking(Dispatchers.IO) { MacAdbSigner.create() }
    val signer = DeferredAdbSigner(workScope) { signer0 }
    val keyInfo = MacSignerKeyInfo(signer)
    val sessions = AdbSessionManager(PlainSocketFactory(), signer, tls = null, clock = clock, scope = workScope, log = { CytLog.i(it) })
    val prober: Prober = AdbProber(clock, known = mapOf(
        tv.cleanyour.core.model.Sha256(PinnedLauncher.SHA256) to tv.cleanyour.core.model.Sha256(PinnedLauncher.SIGNER_SHA256),
        tv.cleanyour.core.model.Sha256(PinnedCurtain.SHA256) to tv.cleanyour.core.model.Sha256(PinnedCurtain.SIGNER_SHA256),
    ))
    val candidateChoices = tv.cleanyour.core.flows.CandidateChoices(documents)
    val profiles = BundledProfileSource(consent = candidateChoices)
    val facts = BundledFactsTable()
    val renderer: OpRenderer = ShellRenderer()
    val configTransport: ConfigTransport = FileOverlayTransport(prober)
    val planner = DefaultPlanner(clock, idGen, renderer, configTransport, appVersion, profiles = profiles,
        curtainSigner = tv.cleanyour.core.model.Sha256(PinnedCurtain.SIGNER_SHA256),
        keepUpdatesOn = !store.updatesMayGoOff)
    val snapshots = DocumentSnapshotStore(documents)
    val journal = FileJournal(dataDir)
    val plans = DocumentPlanStore(documents)
    private val wrongFocus = ConcurrentHashMap<tv.cleanyour.core.model.TvId, tv.cleanyour.core.model.Component>()
    val engine: Engine = tv.cleanyour.app.LiveSessionEngine(DefaultEngine(renderer, prober, journal, snapshots, plans, clock, workScope, profiles, log = { CytLog.i(it) },
        onWrongFocus = { tvId, focus -> wrongFocus[tvId] = focus }), sessions, tvs)
    val restoreFiles = DefaultTvRestoreFiles(clock, zone)
    val restoreNote = PlainRestoreNote()
    val bundleWriter = ZipRestoreBundleWriter(renderer, clock, appVersion, profiles, zone)
    val blobs = FileBlobStore(MacPaths.caches, MacPaths.appSupport)
    val themes = MaterializedThemeSource(BundledThemeSource(), blobs, onError = { m, t -> CytLog.w(m, t) })
    val inspector = MacApkInspector()
    val launcherPin = BundledLauncherPin(blobs)
    val curtainPin = BundledCurtainPin(blobs)
    private val hostAllowed: (String) -> Boolean = { DownloadHosts.isAllowed(it, store.hosts) }
    val http = UrlConnectionFetcher(urlAllowed = hostAllowed)
    val seedIndex: IndexBundle? = runCatching { BundledAssets.seedIndex() }.onFailure { CytLog.w("seed index missing", it) }.getOrNull()
    val registry = IndexRegistry(http, documents, clock, seedIndex, sources = null, TrustRoots.indexVerifier())
    val fetcher = store.addOnFetcher {
        InstallableOnlyFetcher(ResumableArtifactFetcher(http, blobs, blobs, inspector, urlAllowed = hostAllowed)) { registry.installableIndex() }
    }
    val seams = Seams(
        sessions = sessions, keyInfo = keyInfo, prober = prober, profiles = profiles, facts = facts, themes = themes,
        planner = planner, engine = engine, journal = journal, configTransport = configTransport, snapshots = snapshots,
        restoreFiles = restoreFiles, restoreNote = restoreNote, bundleWriter = bundleWriter, blobs = blobs,
        launcherPin = launcherPin, registry = registry, fetcher = fetcher, inspector = inspector, http = http, curtainPin = curtainPin,
    )
    val gate = GateKeeper(credentialGate, clock, copy)
    val ledger = RunLedger(documents, journal)
    val runner = PlanRunner(planner, engine, gate, ledger, facts, snapshots, prober)
    val restorePoint = RestorePointWriter(restoreFiles, blobs, ledger, runner)
    val access = TvAccess(sessions, discovery, tvs, clock, log = FlowLog { CytLog.i(it) })
    val sessionEnd = SessionEnd(sessions, discovery, tvs, runner, foreground)
    val homePrefs = HomePrefs(documents)
    val appPrefs = AppPrefs(documents)
    val openWrites = OpenWrites()
    val diagnostics = LogDiagnostics(appVersion) { "Clean Your TV $appVersion, macOS ${System.getProperty("os.version")}" }
    val about = AppAbout(appVersion, store.flavour, "Mac", "macOS ${System.getProperty("os.version")}", testBuild = false)
    val restarts = tv.cleanyour.core.flows.Restarts(documents)
    val homeDecisions = HomeDecisions(documents)
    val screenLock = ScreenLock { credentialGate.hasScreenLock() }
    val updates = store.updateChecker(http)
    val setupDeps = SetupDeps(
        discovery = discovery, sessions = sessions, prober = prober, profiles = profiles, facts = facts,
        runner = runner, engine = engine, gate = gate, tvs = tvs, snapshots = snapshots, ledger = ledger,
        launcherPin = launcherPin, themes = themes, restorePoint = restorePoint, restoreNote = restoreNote,
        sessionEnd = sessionEnd, access = access, clock = clock, copy = copy, blobs = blobs, encoder = ConfigEncoder.Codec,
        dock = DockPicker.Ranking, screenLock = screenLock,
        diagnostics = diagnostics, locale = { tv.cleanyour.ui.design.AppLanguage.locale().toLanguageTag() },
        log = FlowLog { CytLog.i(it) }, homePrefs = homePrefs, curtainPin = curtainPin, store = store.rules,
        homeDecisions = homeDecisions, candidates = tv.cleanyour.core.flows.BundledCandidateLists(profiles, candidateChoices),
        about = about, connectDetail = { sessions.lastConnectFailure }, documents = documents,
        wrongFocus = { tvId -> wrongFocus.remove(tvId) }, restarts = restarts,
    )
    val manageDeps = ManageDeps(
        tvs = tvs, sessions = sessions, discovery = discovery, access = access, gate = gate, runner = runner, engine = engine,
        ledger = ledger, prober = prober, profiles = profiles, facts = facts, snapshots = snapshots,
        documents = documents, blobs = blobs, themes = themes, launcherPin = launcherPin,
        configTransport = configTransport, restorePoint = restorePoint, bundleWriter = bundleWriter,
        registry = registry, fetcher = fetcher, inspector = inspector, cardDetector = CardAnswerDetector.Unknown,
        sessionEnd = sessionEnd, homePrefs = homePrefs, appPrefs = appPrefs, keyInfo = keyInfo, updates = updates,
        diagnostics = diagnostics, clock = clock, copy = copy, encoder = ConfigEncoder.Codec, appVersion = appVersion,
        openWrites = openWrites, store = store.rules, about = about, homeDecisions = homeDecisions,
        redact = Redactor::redact, log = FlowLog { CytLog.i(it) }, restarts = restarts,
        phoneNetwork = MacPhoneNetwork(),
    )

    init {
        runCatching { MacPaths.ensurePrivate() }.onFailure { CytLog.w("application support folder not private", it) }
        CytLog.init(File(MacPaths.appSupport, "logs"))
        signer.warmUp()
        sessionEnd.watch(scope)
        workScope.launch { runCatching { registry.restore() }.onFailure { CytLog.w("module index restore failed", it) } }
        workScope.launch { runCatching { themes.prepare() }.onFailure { CytLog.w("theme wallpapers not stored", it) } }
        watchRuns()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun watchRuns() {
        scope.launch {
            tvs.tvs.flatMapLatest { list ->
                if (list.isEmpty()) flowOf(emptyList())
                else combine(list.map { tv -> engine.runState(tv.id) }) { states ->
                    list.zip(states.toList()).mapNotNull { (tv, s) ->
                        val plan = s.planOrNull() ?: return@mapNotNull null
                        if (!OperationNotices.needsForeground(plan)) null
                        else OperationNotices.of(tv.id, tv.nickname, s, copy)
                    }
                }
            }.collect { notices ->
                val notice = notices.firstOrNull()
                MacSystem.keepAwake(notice != null)
                notice?.let {
                    val bucket = if (it.look) "look" else (it.percent ?: 0) / 25
                    MacSystem.notify("Clean Your TV", it.text, dedupeKey = "${it.tvId.value}:$bucket")
                }
            }
        }
    }

    fun setup(scope: CoroutineScope, start: SetupStart) = SetupMachine(setupDeps, scope, start)
    fun manage(scope: CoroutineScope, tvId: TvId?) = ManageMachine(manageDeps, scope, tvId)
    fun switchedOff(scope: CoroutineScope, tvId: TvId) = SwitchedOffMachine(manageDeps, scope, tvId)
    fun leftovers(scope: CoroutineScope, tvId: TvId) = LeftoversMachine(manageDeps, scope, tvId)
    fun homeScreen(scope: CoroutineScope, tvId: TvId, again: Boolean = false) = HomeScreenMachine(manageDeps, scope, tvId, again)
    fun modules(scope: CoroutineScope, tvId: TvId) = ModulesMachine(manageDeps, scope, tvId)
    fun restorePoint(scope: CoroutineScope, tvId: TvId) = RestorePointMachine(manageDeps, scope, tvId)
    fun tvSettings(scope: CoroutineScope, tvId: TvId) = TvSettingsMachine(manageDeps, scope, tvId)
    fun appSettings(scope: CoroutineScope) = AppSettingsMachine(manageDeps, scope)
    fun report(scope: CoroutineScope, kind: ReportKind, tvId: TvId?) = ReportMachine(manageDeps, scope, kind, tvId)

    fun close() {
        MacSystem.shutdown()
        scope.cancel()
        workScope.cancel()
    }
}
