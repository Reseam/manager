package app.reseam.manager.data

import app.reseam.manager.platform.AppMounter
import app.reseam.manager.platform.DeviceProfile
import app.reseam.manager.platform.InstalledApps
import app.reseam.manager.platform.Transfer
import app.reseam.manager.platform.enginePath
import app.reseam.sdk.CompatiblePackage
import app.reseam.sdk.InstallMethod
import app.reseam.sdk.writeSplitArchive
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.absolutePath
import io.github.vinceglb.filekit.copyTo
import io.github.vinceglb.filekit.div
import io.github.vinceglb.filekit.exists
import io.github.vinceglb.filekit.name
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
sealed interface AppSource {
    val versionName: String?

    /** [site] is the id of the site to download from, or null for the service's default, as before there was a choice. */
    @Serializable
    data class Download(override val versionName: String?, val site: String? = null) : AppSource

    @Serializable
    data class Installed(override val versionName: String?) : AppSource

    @Serializable
    data class Saved(val id: String, override val versionName: String?) : AppSource

    @Serializable
    data class File(val path: String, override val versionName: String?) : AppSource
}

data class ResolvedApk(val apkPath: String, val splitPaths: List<String>, val saved: SavedApk?, val identity: AppIdentity? = saved?.identity)

sealed interface ResolveProgress {
    data object Preparing : ResolveProgress
    data class Downloading(val transfer: Transfer) : ResolveProgress
}

sealed interface AndroidFit {
    data object Unknown : AndroidFit

    data object Runs : AndroidFit

    data class Needs(val android: String) : AndroidFit
}

data class VersionSource(val id: String, val name: String, val official: Boolean)

/** A version the patches of [sources] take. */
data class VersionOption(val versionName: String?, val patchCount: Int, val sources: List<VersionSource>, val android: AndroidFit = AndroidFit.Unknown)

/** The versions to recommend: the first overall, and the first of each source. */
fun List<VersionOption>.recommended(): Set<String?> =
    (take(1) + flatMap { it.sources }.distinct().map { source -> first { source in it.sources } }).map { it.versionName }.toSet()

/** The versions the official patches take come first. Patches for any app take every version, so they decide whether the newest is offered but are not counted. */
fun versionOptions(entries: List<Pair<VersionSource, CompatiblePackage>>, universal: Boolean): List<VersionOption> {
    fun option(version: String?, taking: List<Pair<VersionSource, CompatiblePackage>>) = VersionOption(version, taking.size, taking.map { it.first }.distinct().sortedByDescending { it.official })
    val anyVersion = entries.filter { (_, app) -> app.versions.isEmpty() }
    val pinned = entries.flatMap { entry -> entry.second.versions.map { it to entry } }.groupBy({ it.first }, { it.second }).entries
        .map { (version, taking) -> option(version, taking + anyVersion) }
        .sortedWith(compareByDescending<VersionOption> { option -> option.sources.any { it.official } }.thenByDescending { it.patchCount }.thenBy(NewestFirst) { it.versionName.orEmpty() })
    return pinned + listOfNotNull(option(null, anyVersion).takeIf { anyVersion.isNotEmpty() || universal || pinned.isEmpty() })
}

data class PickedApp(val packageName: String, val source: AppSource)

class ApkSources(
    private val identities: AppIdentityReader,
    private val downloader: Downloader,
    private val requirements: AndroidRequirements,
    private val savedApks: SavedApkRepository,
    private val patchedApps: PatchedAppRepository,
    private val installedApps: InstalledApps?,
    private val mounter: AppMounter?,
    private val device: DeviceProfile?,
    private val originals: PlatformFile,
) {
    /**
     * A download is the build the service picks for [fit]. With [anyAndroid], it may need a newer Android than the
     * device's, when the user picked the version anyway.
     */
    suspend fun resolve(packageName: String, source: AppSource, fit: Fit, anyAndroid: Boolean = false, onProgress: (ResolveProgress) -> Unit): ResolvedApk = when (source) {
        is AppSource.Download -> download(packageName, source, fit, anyAndroid, onProgress)
        is AppSource.Installed -> installed(packageName)
        is AppSource.Saved -> savedApks.find(source.id)?.let { ResolvedApk(it.path, emptyList(), it) } ?: throw Failure.SourceMissing()
        is AppSource.File -> if (withContext(Dispatchers.IO) { PlatformFile(source.path).exists() }) ResolvedApk(source.path, emptyList(), null, identities.read(source.path)) else throw Failure.SourceMissing()
    }

    /** Each site is asked in turn, like every question to the service. */
    suspend fun listings(packageName: String): SiteListings = SiteListings(downloader.sites().associateWith { listing(packageName, it) })

    suspend fun pick(file: PlatformFile): PickedApp {
        val path = file.enginePath
        if (path != null) {
            val identity = identities.read(path)
            return PickedApp(identity.packageName ?: throw Failure.NoPackageName(), AppSource.File(path, identity.versionName))
        }
        val saved = savedApks.save(file.name.substringAfterLast('.', "apk"), SavedApkOrigin.File) { withContext(Dispatchers.IO) { file.copyTo(it) } }
        return PickedApp(saved.packageName ?: throw Failure.NoPackageName(), AppSource.Saved(saved.id, saved.versionName))
    }

    /** Copies an installed app's APKs into the saved ones, its splits in one `.apks` archive, before a build replaces it. */
    suspend fun saveInstalled(apk: ResolvedApk): SavedApk = savedApks.save(if (apk.splitPaths.isEmpty()) "apk" else "apks", SavedApkOrigin.Installed) { file ->
        withContext(Dispatchers.IO) {
            if (apk.splitPaths.isEmpty()) PlatformFile(apk.apkPath).copyTo(file) else writeSplitArchive(listOf(apk.apkPath) + apk.splitPaths, file.absolutePath())
        }
    }

    private suspend fun download(packageName: String, source: AppSource.Download, fit: Fit, anyAndroid: Boolean, onProgress: (ResolveProgress) -> Unit): ResolvedApk {
        onProgress(ResolveProgress.Preparing)
        val versionName = source.versionName
        val builds = downloader.builds(packageName, versionName, fit, device, source.site)
        if (versionName != null) requirements.record(packageName, versionName, builds)
        val build = builds.chosen?.takeIf { anyAndroid || it.runsOn(device) } ?: throw Failure.NoFittingBuild()
        val sourceBuild = SourceBuild(source.site ?: DefaultSource, build.id)
        val apk = savedApks.downloaded(sourceBuild) ?: run {
            val target = downloader.resolve(build, source.site)
            val extension = when (build.container) {
                BuildContainer.Apk -> "apk"
                BuildContainer.Bundle -> "apkm"
            }
            savedApks.save(extension, SavedApkOrigin.Download, sourceBuild) { file ->
                downloader.download(target, file) { onProgress(ResolveProgress.Downloading(it)) }
            }
        }
        if (apk.packageName != packageName) {
            savedApks.remove(apk.id)
            throw Failure.WrongDownload(packageName)
        }
        return ResolvedApk(apk.path, emptyList(), apk)
    }

    private suspend fun listing(packageName: String, site: DownloadSite): SiteListing = try {
        val page = downloader.versions(packageName, site.id)
        SiteListing.Listed(page.versions.map { it.version }, complete = page.pages == 1)
    } catch (_: Failure.DownloadUnavailable) {
        SiteListing.Missing
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        SiteListing.Unknown
    }

    /** A mounted app's paths show the patched APKs, so the originals are copied out from under the mount. */
    private suspend fun installed(packageName: String): ResolvedApk {
        val app = installedApps?.query(listOf(packageName))?.firstOrNull() ?: throw Failure.NotInstalled(packageName)
        val mounter = mounter
        if (mounter == null || patchedApps.find(PatchedAppKey(packageName, InstallMethod.MOUNT)).first() == null || !mounter.isMounted(packageName)) {
            return ResolvedApk(app.apkPath, app.splitPaths, null)
        }
        val copies = mounter.copyOriginals(packageName, originals / packageName)
        return ResolvedApk(copies.first().absolutePath(), copies.drop(1).map { it.absolutePath() }, null)
    }
}
