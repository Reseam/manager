package app.reseam.manager

import app.reseam.manager.data.AndroidRequirementLibrary
import app.reseam.manager.data.AndroidRequirements
import app.reseam.manager.data.AnnouncementRepository
import app.reseam.manager.data.ApkSources
import app.reseam.manager.data.AppIdentityReader
import app.reseam.manager.data.AppListingLibrary
import app.reseam.manager.data.AppListings
import app.reseam.manager.data.AppSettingsLibrary
import app.reseam.manager.data.AppSettingsRepository
import app.reseam.manager.data.BundleLibrary
import app.reseam.manager.data.BundleRepository
import app.reseam.manager.data.BundleSyncer
import app.reseam.manager.data.Catalog
import app.reseam.manager.data.CommunityRepository
import app.reseam.manager.data.CrashLibrary
import app.reseam.manager.data.CrashReportRepository
import app.reseam.manager.data.DefaultDownloaderBaseUrl
import app.reseam.manager.data.DefaultSource
import app.reseam.manager.data.Downloader
import app.reseam.manager.data.JsonStore
import app.reseam.manager.data.ManagerUpdater
import app.reseam.manager.data.MountedCrashCollector
import app.reseam.manager.data.PatchDraftLibrary
import app.reseam.manager.data.PatchDraftRepository
import app.reseam.manager.data.PatchedAppLibrary
import app.reseam.manager.data.PatchedAppRepository
import app.reseam.manager.data.SavedApkLibrary
import app.reseam.manager.data.SavedApkRepository
import app.reseam.manager.data.Settings
import app.reseam.manager.data.SettingsSerializer
import app.reseam.manager.data.SettingsRepository
import app.reseam.manager.data.SigningKeyRepository
import app.reseam.manager.data.SourceImports
import app.reseam.manager.platform.ApkPresentationReader
import app.reseam.manager.platform.AppMounter
import app.reseam.manager.platform.ArtifactAction
import app.reseam.manager.platform.cacheTextResponses
import app.reseam.manager.platform.BackgroundRun
import app.reseam.manager.platform.BackgroundUpdates
import app.reseam.manager.platform.DeviceProfile
import app.reseam.manager.platform.InstalledApps
import app.reseam.manager.platform.ManagerInstaller
import app.reseam.manager.platform.ReportShare
import app.reseam.manager.platform.SourceSession
import app.reseam.manager.platform.MountedSettings
import app.reseam.manager.platform.SystemCrashLogs
import app.reseam.manager.resources.Res
import app.reseam.manager.resources.notify_updating_title
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.div
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

class AppGraph(
    dataDirectory: PlatformFile,
    cacheDirectory: PlatformFile,
    val installedApps: InstalledApps?,
    artifactAction: ArtifactAction,
    val mounter: AppMounter?,
    presentation: ApkPresentationReader,
    sourceSession: SourceSession,
    val device: DeviceProfile?,
    val backgroundRun: BackgroundRun?,
    val backgroundUpdates: BackgroundUpdates?,
    managerInstaller: ManagerInstaller?,
    /** Null where there is no share sheet, as on desktop: reports are saved instead. */
    val reportShare: ReportShare?,
    /** Null where Manager can't mount, as on desktop. */
    crashLogs: SystemCrashLogs?,
    /** Null where Manager can't mount, as on desktop. */
    mountedSettings: MountedSettings?,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val appIdentities = AppIdentityReader(cacheDirectory / "icons", presentation)
    val notices = Notices()
    val settings = SettingsRepository(JsonStore(dataDirectory, "settings.json", SettingsSerializer, Settings()))
    val patchedApps = PatchedAppRepository(JsonStore(dataDirectory, "patched.json", PatchedAppLibrary.serializer(), PatchedAppLibrary(), PatchedAppLibrary::migrated), dataDirectory / "patched")
    val patchDrafts = PatchDraftRepository(JsonStore(dataDirectory, "patch-drafts.json", PatchDraftLibrary.serializer(), PatchDraftLibrary()))
    val bundles = BundleRepository(JsonStore(dataDirectory, "bundles.json", BundleLibrary.serializer(), BundleLibrary()), dataDirectory / "bundles", patchedApps::replaceBundle)

    /** The apps the enabled sources patch, built once off the main thread for every screen. */
    val catalog: StateFlow<Catalog?> = bundles.catalog.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)
    val bundleSyncer = BundleSyncer(scope, bundles, settings, notices)
    val sourceImports = SourceImports(scope, bundles)
    val signingKeys = SigningKeyRepository(dataDirectory / "signing")
    val savedApks = SavedApkRepository(JsonStore(dataDirectory, "saved-apks.json", SavedApkLibrary.serializer(), SavedApkLibrary()), dataDirectory / "saved-apks", appIdentities)
    private val downloader = Downloader(DefaultDownloaderBaseUrl, sourceSession, DefaultSource)
    val androidRequirements = AndroidRequirements(JsonStore(cacheDirectory, "android-requirements.json", AndroidRequirementLibrary.serializer(), AndroidRequirementLibrary()), downloader, device)
    val apkSources = ApkSources(appIdentities, downloader, androidRequirements, savedApks, patchedApps, installedApps, mounter, device, cacheDirectory / "originals")
    val appListings = AppListings(JsonStore(cacheDirectory, "app-listings.json", AppListingLibrary.serializer(), AppListingLibrary()), cacheDirectory / "listing-icons", downloader)
    val actions = PatchedAppActions(artifactAction, mounter, installedApps, patchedApps, settings, notices)
    val patcher = Patcher(bundles, signingKeys, patchedApps, savedApks, apkSources, settings, device)
    val announcements = AnnouncementRepository(settings)
    val community = CommunityRepository(settings)
    val managerUpdates = ManagerUpdater(scope, settings, cacheDirectory / "manager-update", managerInstaller)
    val appUpdates = AppUpdatePlanner(scope, bundles, catalog, patchedApps, savedApks, settings, installedApps, downloader, androidRequirements, device)
    val appUpdater = AppUpdater(scope, bundles, apkSources, patcher, patchedApps, actions, artifactAction, settings, backgroundRun) { getString(Res.string.notify_updating_title, it) }
    val updateChecks = UpdateChecks(scope, announcements, managerUpdates, bundleSyncer, appUpdates)
    val crashReports = CrashReportRepository(JsonStore(dataDirectory, "crashes.json", CrashLibrary.serializer(), CrashLibrary()), dataDirectory / "crashes")
    val mountedCrashes = crashLogs?.let { MountedCrashCollector(it, patchedApps, crashReports) }
    val appSettings = AppSettingsRepository(JsonStore(dataDirectory, "app-settings.json", AppSettingsLibrary.serializer(), AppSettingsLibrary()), mountedSettings)
    val debugReports = DebugReports(installedApps, actions, bundles, signingKeys, settings, crashReports, appSettings, device)
    private val crashesToShow = Channel<String>(Channel.CONFLATED)

    /** Crash reports to open, by id, as their notifications are tapped. */
    val shownCrashes: Flow<String> = crashesToShow.receiveAsFlow()

    fun showCrash(id: String) {
        crashesToShow.trySend(id)
    }

    fun collectMountedCrashes() {
        mountedCrashes?.let { scope.launch { notices.attempt { it.collect() } } }
    }

    /** Starts every update found that isn't already running. */
    fun updateAllApps() {
        scope.launch { appUpdater.start(appUpdates.updates.first()) }
    }

    init {
        cacheTextResponses(cacheDirectory / "http")
        scope.launch {
            notices.attempt { bundles.load() }
                ?.filterNot { (bundle) -> bundle.official }
                ?.forEach { (bundle, problem) -> notices.post(Notice.BundleRemoved(bundle.name, problem)) }
        }
        scope.launch {
            notices.attempt {
                savedApks.clearStaging()
                savedApks.dropMissing()
                savedApks.dropSuperseded()
                patchedApps.clearStaging()
            }
        }
        backgroundUpdates?.schedule()
        scope.launch {
            patchedApps.apps.collect { apps ->
                val builds = apps.map { it.key }.toSet()
                notices.attempt {
                    crashReports.retain(builds)
                    appSettings.retain(builds)
                }
            }
        }
        scope.launch {
            catalog.filterNotNull().collectLatest { catalog ->
                val packageNames = catalog.apps.map { it.packageName }
                val installed = installedApps?.query(packageNames)?.map { it.packageName }.orEmpty().toSet()
                // Names are a nicety: without one the package name shows, and the next launch asks again.
                try {
                    appListings.refresh(packageNames - installed)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            }
        }
    }
}
