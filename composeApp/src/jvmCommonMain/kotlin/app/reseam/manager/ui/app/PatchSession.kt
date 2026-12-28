package app.reseam.manager.ui.app

import app.reseam.manager.AppGraph
import app.reseam.manager.PatchEditor
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.CommunityBundle
import app.reseam.manager.data.Fit
import app.reseam.manager.data.PatchDraft
import app.reseam.manager.data.PatchedAppRepository
import app.reseam.manager.data.SiteListings
import app.reseam.manager.data.SourceInput
import app.reseam.manager.data.VersionOption
import app.reseam.manager.ui.components.AppLook
import app.reseam.manager.ui.lookOf
import app.reseam.sdk.InstallMethod
import app.reseam.sdk.OptionValue
import app.reseam.sdk.PatchPreset
import app.reseam.sdk.PatchRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Starts from the version most patches support that runs on the device, never the installed copy: it may already be
 * patched. Patches start as the user last left them on this page, else as the app's newest build has them, so patching
 * again keeps the user's choice, as an update does.
 */
class PatchSession(private val graph: AppGraph, val packageName: String, picked: AppSource?) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val appState = MutableStateFlow(AppLook(packageName, packageName))
    val app: StateFlow<AppLook> = appState.asStateFlow()

    private val editorState = MutableStateFlow<PatchEditor?>(null)

    val editor: StateFlow<PatchEditor?> = editorState.asStateFlow()

    private val unusedSources = editorState.filterNotNull().map { it.unused }
        .onStart { emit(graph.patchDrafts.of(packageName)?.unusedBundles ?: latestBuild()?.unusedBundles.orEmpty()) }
        .distinctUntilChanged()

    private val apk = ApkChoice(scope, graph, packageName, picked, unusedSources)
    val versions: StateFlow<List<VersionOption>> = apk.versions
    val source: StateFlow<AppSource?> = apk.source
    val listings: StateFlow<SiteListings?> = apk.listings

    /** Held while the editor is built or an edit plans, so neither overwrites the other. */
    private val editing = Mutex()

    private val editedState = MutableStateFlow(picked != null)

    /** The user picked the source or patches here, so a run follows this page instead of what an update would take. */
    val edited: StateFlow<Boolean> = editedState.asStateFlow()

    private val mountState = MutableStateFlow(false)
    val mount: StateFlow<Boolean> = mountState.asStateFlow()

    val addable: StateFlow<Map<String, CommunityBundle>> = graph.addableSources().stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val fitState = MutableStateFlow(Fit.Device)

    /** Who the build is for, as the app's last build was made unless the user picks another. */
    val fit: StateFlow<Fit> = fitState.asStateFlow()

    init {
        scope.launch { appState.value = graph.lookOf(packageName) }
        scope.launch { graph.community.load() }
        scope.launch {
            val mounted = graph.patchedApps.builds(packageName).first().firstOrNull()?.installMethod == InstallMethod.MOUNT
            mountState.value = mounted && graph.settings.settings.value.mountWithRoot
            replan { it.mount(mountState.value) }
        }
        scope.launch {
            val build = latestBuild()
            if (!editedState.value) build?.let { fitState.value = it.fit }
            if (graph.patchDrafts.of(packageName) != null) editedState.value = true
            combine(graph.bundles.active.filterNotNull(), source.filterNotNull().map { it.versionName }.distinctUntilChanged()) { patches, version -> patches to version }
                .collect { (patches, version) ->
                    editing.withLock {
                        val allowed = graph.settings.settings.value.allowIncompatiblePatches
                        val draft = graph.patchDrafts.of(packageName)
                        editorState.value = withContext(Dispatchers.Default) {
                            (draft?.let { PatchEditor.of(it, patches, version, allowed) }
                                ?: build?.let { PatchEditor.of(it, patches, version, allowed) }
                                ?: PatchEditor.from(patches, packageName, version, allowed)).mount(mountState.value).prepared()
                        }
                    }
                }
        }
        scope.launch {
            graph.settings.settings.map { it.allowIncompatiblePatches }.distinctUntilChanged().collect { allowed -> replan { it.allow(allowed) } }
        }
    }

    private suspend fun latestBuild() = graph.patchedApps.latest(packageName)

    fun choose(source: AppSource) {
        apk.choose(source)
        editedState.value = true
    }

    fun setFit(fit: Fit) {
        fitState.value = fit
        editedState.value = true
    }

    fun setMount(mount: Boolean) {
        mountState.value = mount
        editedState.value = true
        scope.launch { replan { it.mount(mount) } }
    }

    fun toggle(reference: PatchRef, enabled: Boolean) = userEdit { it.toggle(reference, enabled) }

    fun setOption(reference: PatchRef, key: String, value: OptionValue?) = userEdit { it.setOption(reference, key, value) }

    fun apply(preset: PatchPreset) = userEdit { it.apply(preset) }

    fun apply(preset: PatchPreset, bundle: String) = userEdit { it.apply(preset, bundle) }

    fun use(source: String, used: Boolean) = userEdit { it.use(source, used) }

    fun start(bundle: String, profile: String?) = userEdit { it.start(bundle, profile) }

    fun review(source: CommunityBundle) = graph.sourceImports.open(SourceInput.Link(source.indexUrl))

    /** The editor once the builds and edits already asked for have planned. */
    suspend fun settled(): PatchEditor? = editing.withLock { editorState.value }

    /** The choice outlives the page, so leaving it keeps what the user picked. */
    private fun userEdit(transform: (PatchEditor) -> PatchEditor) {
        if (editorState.value == null) return
        editedState.value = true
        scope.launch {
            withContext(NonCancellable) {
                val editor = replan(transform) ?: return@withContext
                graph.patchDrafts.save(PatchDraft(packageName, editor.selection(), editor.unused))
            }
        }
    }

    /** Plans [transform] of the editor off the main thread, after the builds and edits asked for before it. */
    private suspend fun replan(transform: (PatchEditor) -> PatchEditor): PatchEditor? = editing.withLock {
        val editor = editorState.value ?: return@withLock null
        withContext(Dispatchers.Default) { transform(editor).prepared() }.also { editorState.value = it }
    }

    override fun close() = scope.cancel()
}

internal suspend fun PatchedAppRepository.latest(packageName: String) = builds(packageName).first().maxByOrNull { it.patchedAtEpochMs }
