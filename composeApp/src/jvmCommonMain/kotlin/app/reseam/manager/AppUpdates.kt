package app.reseam.manager

import app.reseam.manager.data.AndroidFit
import app.reseam.manager.data.AndroidRequirementLibrary
import app.reseam.manager.data.AndroidRequirements
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.BundleRepository
import app.reseam.manager.data.Catalog
import app.reseam.manager.data.Downloader
import app.reseam.manager.data.Fit
import app.reseam.manager.data.PatchedApp
import app.reseam.manager.data.PatchedAppRepository
import app.reseam.manager.data.SavedApk
import app.reseam.manager.data.SavedApkRepository
import app.reseam.manager.data.SettingsRepository
import app.reseam.manager.data.VersionOption
import app.reseam.manager.data.isNewerVersion
import app.reseam.manager.platform.DeviceProfile
import app.reseam.manager.platform.InstalledApp
import app.reseam.manager.platform.InstalledApps
import app.reseam.sdk.BuildRecord
import app.reseam.sdk.ChangesRequest
import app.reseam.sdk.InstallMethod
import app.reseam.sdk.PatchMetadata
import app.reseam.sdk.changes
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.exists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Why a patched app should be patched again. */
sealed interface UpdateReason {
    /** Patches it took up changed, new ones apply to it, or ones it has are gone. */
    data object Patches : UpdateReason

    /** The patches support a newer [versionName] of the app, which Manager downloads. */
    data class Version(val versionName: String) : UpdateReason

    /** The store updated the installed app it was patched from, to [versionName]. */
    data class Original(val versionName: String) : UpdateReason
}

/**
 * Patching [app] again from [source], with the patches and options it has. A [held] update stopped before on the same
 * version and patches, so it isn't offered again; it is listed only while that stop shows.
 */
data class AppUpdate(val app: PatchedApp, val source: AppSource, val reason: UpdateReason, val held: Boolean = false)

/**
 * Which patched apps an update would change. Only apps that are on the device count, since an update replaces
 * them; without a device (desktop) every build counts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdatePlanner(
    scope: CoroutineScope,
    private val bundles: BundleRepository,
    private val patchedApps: PatchedAppRepository,
    private val savedApks: SavedApkRepository,
    private val settings: SettingsRepository,
    private val installedApps: InstalledApps?,
    private val downloader: Downloader,
    private val requirements: AndroidRequirements,
    private val device: DeviceProfile?,
) {
    /** The newest build the download service has of apps whose patches take any version. */
    private val newest = MutableStateFlow<Map<String, String>>(emptyMap())

    private val rechecks = MutableStateFlow(0)

    /** Every update found, held ones included, planned once for all the screens that show them. */
    val found: SharedFlow<List<AppUpdate>> = combine(patchedApps.apps, bundles.active.filterNotNull(), newest, requirements.known, rechecks) { apps, patches, newest, known, _ ->
        PlanInputs(apps, patches, newest, known)
    }.mapLatest { (apps, patches, newest, known) -> plan(apps, patches, newest, known) }
        .flowOn(Dispatchers.Default)
        .shareIn(scope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), replay = 1)

    /** The updates to offer. */
    val updates: Flow<List<AppUpdate>> = found.map { found -> found.filterNot { it.held } }

    /** Reads the device's apps again: the store may have updated one. */
    fun recheck() {
        rechecks.update { it + 1 }
    }

    /** One app the service can't answer for keeps what it had; the others still update. */
    suspend fun checkNewest() {
        val current = bundles.catalog.filterNotNull().first()
        val apps = patchedApps.apps.first()
        for (app in apps) {
            val newer = current.versions(app.packageName).mapNotNull { it.versionName }.filter { version -> app.versionName?.let { isNewerVersion(version, it) } ?: true }
            requirements.check(app.packageName, newer)
        }
        val unpinned = apps
            .filter { !it.followsOriginal && current.versions(it.packageName).first().versionName == null }
            .associate { it.packageName to it.downloadSite }
        for ((packageName, site) in unpinned) {
            val version = try {
                downloader.builds(packageName, null, Fit.Device, device, site).chosen?.takeIf { it.runsOn(device) }?.versionName
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            if (version != null) newest.update { it + (packageName to version) }
        }
    }

    private suspend fun plan(apps: List<PatchedApp>, patches: Map<String, List<PatchMetadata>>, newest: Map<String, String>, known: AndroidRequirementLibrary): List<AppUpdate> {
        // Built from the patches this plan reads, which the shared catalog can trail.
        val catalog = Catalog.of(patches, bundles.official?.id)
        val saved = savedApks.apks.first()
        val installed = installedApps?.query(apps.flatMap { listOfNotNull(it.packageName, it.installedAs) }.distinct())?.associateBy { it.packageName }
        return apps.filter { installed == null || it.installedAs in installed }
            .mapNotNull { app -> plan(app, installed?.get(app.packageName), catalog, patches, saved, newest, known) }
    }

    private suspend fun plan(
        app: PatchedApp,
        original: InstalledApp?,
        catalog: Catalog,
        patches: Map<String, List<PatchMetadata>>,
        saved: List<SavedApk>,
        newest: Map<String, String>,
        known: AndroidRequirementLibrary,
    ): AppUpdate? {
        val versionName = app.versionName ?: return null
        val options = catalog.versions(app.packageName)
        if (app.followsOriginal) {
            val installed = original?.versionName ?: return null
            if (!settings.settings.value.allowIncompatiblePatches && options.excludes(installed)) return newer(app, installed, options, patches, newest, known)
            if (installed != versionName) return offer(AppUpdate(app, AppSource.Installed(installed), UpdateReason.Original(installed)), editor(app, installed, patches))
            return patchUpdate(app, versionName, patches, saved)
        }
        val newer = newer(app, versionName, options, patches, newest, known)
        // A newer version the patches fail on still leaves patch changes for the version the app has.
        if (newer != null && !newer.held) return newer
        return patchUpdate(app, versionName, patches, saved) ?: newer
    }

    /** Patching the version the sources of the app's patches recommend, downloaded, when it is newer than [than] and runs on the device. */
    private fun newer(
        app: PatchedApp,
        than: String,
        options: List<VersionOption>,
        patches: Map<String, List<PatchMetadata>>,
        newest: Map<String, String>,
        known: AndroidRequirementLibrary,
    ): AppUpdate? {
        val fitting = requirements.fit(app.packageName, options, known)
        val bundles = app.patches.map { it.bundle }.toSet()
        val option = fitting.firstOrNull { option -> option.sources.any { it.name in bundles } } ?: fitting.first()
        val target = (if (option.android is AndroidFit.Needs) null else option.versionName ?: newest[app.packageName])?.takeIf { isNewerVersion(it, than) } ?: return null
        return offer(AppUpdate(app, AppSource.Download(target, app.downloadSite), UpdateReason.Version(target)), editor(app, target, patches))
    }

    private suspend fun patchUpdate(app: PatchedApp, versionName: String, patches: Map<String, List<PatchMetadata>>, saved: List<SavedApk>): AppUpdate? {
        val editor = editor(app, versionName, patches)
        if (!patchesChanged(app, editor)) return null
        return offer(AppUpdate(app, currentSource(app, saved), UpdateReason.Patches), editor)
    }

    /**
     * [update] as it is offered: none when its patches can't run on the version it brings, and held when an update to
     * that version was refused before and patching again would make the same build.
     */
    private fun offer(update: AppUpdate, editor: PatchEditor): AppUpdate? {
        if (!editor.runnable) return null
        val held = update.app.held?.takeIf { it.versionName == update.source.versionName } ?: return update
        return update.copy(held = !rebuilds(held.record, editor))
    }

    /**
     * Builds patched before Manager kept their record compare the versions of the sources their patches came from; the
     * others ask the SDK whether patching again, with the choice the app would be patched with, makes another build.
     */
    private fun patchesChanged(app: PatchedApp, editor: PatchEditor): Boolean {
        val record = app.record ?: run {
            val installed = bundles.installed()
            return app.bundles.any { source ->
                app.patches.any { it.bundle == source.name } && installed.firstOrNull { it.id == source.id }?.version != source.version
            }
        }
        // Patches the SDK can't plan can't patch the app again, so there is no update to offer; its page says why.
        if (editor.failure != null) return false
        return rebuilds(record, editor)
    }

    /** Whether patching again with [editor]'s choice makes a build other than [record]. */
    private fun rebuilds(record: BuildRecord, editor: PatchEditor): Boolean =
        changes(ChangesRequest(record.copy(selection = editor.selection()), editor.patches)).isNotEmpty()

    private fun editor(app: PatchedApp, versionName: String?, patches: Map<String, List<PatchMetadata>>): PatchEditor =
        PatchEditor.of(app, patches, versionName, settings.settings.value.allowIncompatiblePatches)

    /** The copy the app was patched from, when Manager still has it; otherwise the same version, downloaded. */
    private suspend fun currentSource(app: PatchedApp, saved: List<SavedApk>): AppSource {
        val source = app.source
        if (source is AppSource.Installed && app.followsOriginal) return source
        saved.firstOrNull { it.path == app.sourceApkPath }?.let { return AppSource.Saved(it.id, it.versionName) }
        if (source is AppSource.File && withContext(Dispatchers.IO) { PlatformFile(source.path).exists() }) return source
        return AppSource.Download(app.versionName, app.downloadSite)
    }
}

/**
 * The original stays on the device beside the build, so updates follow it as the store updates it: a mount, or an
 * install from the installed app under another package. Other builds, and these once the patches [exclude][excludes] the store's
 * version, follow the versions the patches support.
 */
private val PatchedApp.followsOriginal: Boolean
    get() = installMethod == InstallMethod.MOUNT || (source is AppSource.Installed && installedAs != packageName)

/** The app's patches name the versions they take, and [versionName] is not one of them. */
private fun List<VersionOption>.excludes(versionName: String): Boolean =
    any { it.versionName != null } && none { it.versionName == versionName || (it.versionName == null && it.patchCount > 0) }

private data class PlanInputs(val apps: List<PatchedApp>, val patches: Map<String, List<PatchMetadata>>, val newest: Map<String, String>, val known: AndroidRequirementLibrary)
