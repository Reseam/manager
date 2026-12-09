package app.reseam.manager.ui.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.reseam.manager.AppGraph
import app.reseam.manager.data.CrashReport
import app.reseam.manager.data.PatchedApp
import app.reseam.manager.data.PatchedAppKey
import app.reseam.manager.data.SavedApk
import app.reseam.manager.platform.ArtifactAction
import app.reseam.manager.platform.InstalledApp
import app.reseam.manager.platform.InstalledApps
import app.reseam.manager.platform.Transfer
import app.reseam.manager.sdk.text
import app.reseam.manager.ui.ArtifactTasks
import app.reseam.manager.ui.ShownUpdate
import app.reseam.manager.ui.nav.Route
import app.reseam.manager.ui.saveText
import app.reseam.manager.ui.shownUpdates
import app.reseam.sdk.InstallMethod
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.exists
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface MountStatus {
    data object Checking : MountStatus
    data object Mounted : MountStatus
    data object NotMounted : MountStatus
    data object NotInstalled : MountStatus

    data class Updated(val installedVersion: String?) : MountStatus
}

/** What the device says about a patched build. */
data class BuildStatus(val outputExists: Boolean = false, val installed: Boolean = false, val mount: MountStatus = MountStatus.Checking)

/** Adding the sources waiting patches need, with the download of the one being added. */
data class AddingSources(val transfer: Transfer? = null)

data class BuildState(val app: PatchedApp, val status: BuildStatus)

sealed interface Presence {
    data class Installed(val versionName: String?) : Presence
    data object NotInstalled : Presence
}

@OptIn(ExperimentalTime::class)
class AppPageViewModel(private val graph: AppGraph, val session: PatchSession) : ViewModel() {
    private val packageName = session.packageName

    private val statuses = MutableStateFlow<Map<PatchedAppKey, BuildStatus>>(emptyMap())

    val builds: StateFlow<List<BuildState>> = combine(graph.patchedApps.builds(packageName), statuses) { apps, statuses ->
        apps.map { BuildState(it, statuses[it.key] ?: BuildStatus()) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val crashes: StateFlow<Map<PatchedAppKey, List<CrashReport>>> = graph.crashReports.reports
        .map { reports -> reports.filter { it.build.packageName == packageName }.groupBy { it.build } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val savedApks: StateFlow<List<SavedApk>> = graph.savedApks.apks
        .map { apks -> apks.filter { it.packageName == packageName }.sortedByDescending { it.savedAtEpochMs } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Without a device, as on desktop, every build is for any phone. */
    val canChooseFit: Boolean = graph.device != null

    val canMount: StateFlow<Boolean> = graph.settings.settings
        .map { it.mountWithRoot && graph.mounter != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val updatingPatches: StateFlow<Boolean> = graph.bundles.updating
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The update this app has, if any: Home lists the same one. */
    val update: StateFlow<ShownUpdate?> = graph.shownUpdates()
        .map { updates -> updates.firstOrNull { it.update.app.packageName == packageName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val artifactKind: ArtifactAction.Kind = graph.actions.kind
    val canOpenApps: Boolean = graph.installedApps != null

    private val presenceState = MutableStateFlow<Presence?>(null)

    val presence: StateFlow<Presence?> = presenceState.asStateFlow()

    val tasks = ArtifactTasks(viewModelScope, graph.notices, graph.actions, graph.patchedApps) { refresh() }

    init {
        viewModelScope.launch { refresh() }
    }

    private val addingState = MutableStateFlow<AddingSources?>(null)

    /** The sources the waiting patches need are being added or turned on, before the run starts. */
    val addingSources: StateFlow<AddingSources?> = addingState.asStateFlow()

    /**
     * Adds the community sources and turns on the left-out ones that the waiting patches need, then starts the run once
     * the patches plan to run. A patch that then needs options opens the patch list instead.
     */
    fun addSourcesAndRun(onRun: (Route.Run) -> Unit, onOptionsNeeded: () -> Unit) {
        val editor = session.editor.value ?: return
        val addable = session.addable.value
        val sources = editor.neededSources.keys.filter { editor.unusedSource(it) != null || it in addable }.toSet()
        viewModelScope.launch {
            addingState.value = AddingSources()
            try {
                graph.notices.attempt {
                    for (name in sources) {
                        val unused = editor.unusedSource(name)
                        if (unused != null) session.use(unused.id, true) else addable.getValue(name).let { graph.bundles.add(it.indexUrl, it.publicKey) { transfer -> addingState.value = AddingSources(transfer) } }
                    }
                } ?: return@launch
                session.editor.filterNotNull().first { current -> current.waiting.none { row -> row.missingSources.any(sources::contains) } }
                route()?.let(onRun) ?: onOptionsNeeded()
            } finally {
                addingState.value = null
            }
        }
    }

    private var starting: Job? = null

    /** Starts the run once the patch edits already made have planned. */
    fun run(onRun: (Route.Run) -> Unit) {
        if (starting?.isActive == true) return
        starting = viewModelScope.launch { route()?.let(onRun) }
    }

    private suspend fun route(): Route.Run? {
        val editor = session.settled()?.takeIf { it.runnable } ?: return null
        val source = session.source.value ?: return null
        return Route.Run(packageName, source, editor.selection(), editor.enabled.map { it.reference.text }, session.mount.value, session.fit.value, editor.unused, Clock.System.now().toEpochMilliseconds())
    }

    fun startUpdate() {
        update.value?.let { graph.appUpdater.start(listOf(it.update)) }
    }

    fun exportDebugReport(app: PatchedApp) {
        viewModelScope.launch {
            graph.notices.attempt { graph.notices.saveText("reseam-debug-${app.packageName}") { graph.debugReports.of(app) } }
        }
    }

    /** The page stays for the app's other build, and closes with its last. */
    fun remove(build: PatchedAppKey, onLast: () -> Unit) = tasks.remove(build) {
        if (graph.patchedApps.builds(packageName).first().isEmpty()) onLast()
    }

    fun shouldAskRunPermissions(): Boolean = !graph.settings.settings.value.askedRunPermissions

    fun runPermissionsAsked() {
        viewModelScope.launch { graph.notices.attempt { graph.settings.update { it.copy(askedRunPermissions = true) } } }
    }

    fun openPatched(app: PatchedApp) {
        app.installedAs?.let(graph.actions::open)
    }

    private suspend fun refresh() {
        val installed = graph.installedApps
        val original = installed?.query(listOf(packageName))?.firstOrNull()
        if (installed != null) presenceState.value = original?.let { Presence.Installed(it.versionName) } ?: Presence.NotInstalled
        statuses.value = graph.patchedApps.builds(packageName).first().associate { it.key to status(it, installed, original) }
    }

    private suspend fun status(patched: PatchedApp, installed: InstalledApps?, original: InstalledApp?): BuildStatus {
        val outputExists = withContext(Dispatchers.IO) { PlatformFile(patched.apkPath).exists() }
        if (installed == null) return BuildStatus(outputExists)
        return BuildStatus(
            outputExists = outputExists,
            installed = patched.installedAs?.let { installed.query(listOf(it)).isNotEmpty() } == true,
            mount = when {
                patched.installMethod != InstallMethod.MOUNT -> MountStatus.NotMounted
                original == null -> MountStatus.NotInstalled
                graph.actions.isMounted(packageName) -> MountStatus.Mounted
                original.versionName != patched.versionName -> MountStatus.Updated(original.versionName)
                else -> MountStatus.NotMounted
            },
        )
    }
}
