package app.reseam.manager

import app.reseam.manager.data.AndroidRequirementLibrary
import app.reseam.manager.data.AndroidRequirements
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.BundleRepository
import app.reseam.manager.data.Downloader
import app.reseam.manager.data.Fit
import app.reseam.manager.data.PatchedApp
import app.reseam.manager.data.PatchedAppRepository
import app.reseam.manager.data.SavedApkRepository
import app.reseam.manager.data.SettingsRepository
import app.reseam.manager.platform.DeviceProfile
import app.reseam.manager.platform.InstalledApps
import app.reseam.sdk.PatchMetadata
import app.reseam.sdk.compareAppVersions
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
            val newer = current.versions(app.packageName).mapNotNull { it.version }.filter { compareAppVersions(it, app.version) > 0 || app.versionName == null }
            requirements.check(app.packageName, newer.mapNotNull { it.name })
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
        val saved = savedApks.apks.first()
        val installed = installedApps?.query(apps.flatMap { listOfNotNull(it.packageName, it.installedAs) }.distinct())?.associateBy { it.packageName }
        val plan = UpdatePlan(bundles, settings, requirements, patches, saved, newest, known)
        return apps.filter { installed == null || it.installedAs in installed }
            .mapNotNull { app -> plan.updateFor(app, installed?.get(app.packageName)) }
    }
}

private data class PlanInputs(val apps: List<PatchedApp>, val patches: Map<String, List<PatchMetadata>>, val newest: Map<String, String>, val known: AndroidRequirementLibrary)
