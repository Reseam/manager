package app.reseam.manager

import app.reseam.manager.data.Failure
import app.reseam.manager.data.PatchedApp
import app.reseam.manager.data.PatchedAppKey
import app.reseam.manager.data.PatchedAppRepository
import app.reseam.manager.data.SettingsRepository
import app.reseam.manager.data.exportArtifact
import app.reseam.manager.platform.ApkSet
import app.reseam.manager.platform.AppMounter
import app.reseam.manager.platform.ArtifactAction
import app.reseam.manager.platform.ArtifactOutcome
import app.reseam.manager.platform.HelperApps
import app.reseam.manager.platform.InstallFailure
import app.reseam.manager.platform.InstalledApps
import app.reseam.manager.sdk.apkSet
import app.reseam.manager.sdk.artifactApks
import app.reseam.manager.sdk.openApkArchive
import app.reseam.sdk.InstallMethod
import app.reseam.sdk.Problem
import app.reseam.sdk.SdkError
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.isDirectory
import io.github.vinceglb.filekit.name
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** What installing a patched app came to, for the screen that asked. */
sealed interface Delivery {
    data class Installed(val packageName: String) : Delivery

    /** An installed app with the same package has to go first: it is signed differently, or a [newer] version. */
    data class Conflict(val packageName: String, val newer: Boolean) : Delivery

    data object Other : Delivery
}

/** Installs, mounts, shares and opens patched apps, posting the outcome as a notice. */
class PatchedAppActions(
    private val artifactAction: ArtifactAction,
    private val mounter: AppMounter?,
    private val installedApps: InstalledApps?,
    private val helperApps: HelperApps?,
    private val patchedApps: PatchedAppRepository,
    private val settings: SettingsRepository,
    private val notices: Notices,
) {
    val kind: ArtifactAction.Kind get() = artifactAction.kind

    val asksBeforeUpdates: Boolean get() = artifactAction.asksBeforeUpdates(installer)

    /** A mount replaces nothing, so only installs ask. */
    fun asksBeforeUpdating(app: PatchedApp): Boolean =
        app.installMethod == InstallMethod.INSTALL && artifactAction.asksBeforeUpdating(app.installedAs ?: app.packageName, installer)

    private val installer get() = settings.settings.value.installer

    suspend fun deliver(key: PatchedAppKey, artifact: PlatformFile): Delivery {
        val outcome = notices.attempt { artifactAction.run(artifact, installer) } ?: return Delivery.Other
        when (outcome) {
            is ArtifactOutcome.Installed -> {
                patchedApps.markInstalled(key, outcome.packageName)
                notices.attempt { installHelpers(outcome.packageName) }
                return Delivery.Installed(outcome.packageName)
            }
            is ArtifactOutcome.Failed -> {
                if (outcome.packageName != null && (outcome.reason == InstallFailure.Conflict || outcome.reason == InstallFailure.Downgrade)) {
                    return Delivery.Conflict(outcome.packageName, newer = outcome.reason == InstallFailure.Downgrade)
                }
                notices.error(Failure.InstallFailed(outcome.reason, outcome.detail))
            }
            ArtifactOutcome.Cancelled -> notices.post(Notice.InstallCancelled)
            ArtifactOutcome.OpenedInstaller -> notices.post(Notice.InstallUnconfirmed)
            ArtifactOutcome.TimedOut -> notices.post(Notice.InstallTimedOut)
            ArtifactOutcome.Revealed, ArtifactOutcome.PermissionRequested -> Unit
        }
        return Delivery.Other
    }

    /** Puts in the helper apps the patched app [packageName] carries. One the user turns down waits for its next version. */
    private suspend fun installHelpers(packageName: String) {
        val declined = settings.settings.value.declinedHelpers
        helperApps?.neededBy(packageName, installer)?.filter { declined[it.packageName] != it.versionCode }?.forEach { helper ->
            if (!helper.installed) notices.post(Notice.HelperNeeded(helper.name))
            if (helperApps.install(helper, installer) == ArtifactOutcome.Cancelled) {
                settings.update { it.copy(declinedHelpers = it.declinedHelpers + (helper.packageName to helper.versionCode)) }
            }
        }
    }

    /**
     * Uninstalls the [conflicting] app, then installs the patched one in its place. A mount over it, or one waiting for
     * its version, would outlive the uninstall, so it comes off first; only Manager mounts, so without its mount record
     * there is none to ask root about.
     */
    suspend fun replace(key: PatchedAppKey, artifact: PlatformFile, conflicting: String): Delivery {
        val uninstalled = notices.attempt {
            if (patchedApps.find(PatchedAppKey(conflicting, InstallMethod.MOUNT)).first() != null) {
                mounter?.unmount(conflicting)
                patchedApps.markInstalled(PatchedAppKey(conflicting, InstallMethod.MOUNT), null)
            }
            artifactAction.uninstall(conflicting, installer)
        }
        return if (uninstalled == true) deliver(key, artifact) else Delivery.Other
    }

    suspend fun mount(app: PatchedApp): Boolean =
        notices.attempt {
            val mounter = checkNotNull(mounter)
            val patched = artifactApks(PlatformFile(app.apkPath))
            withApkSet(patched.first(), patched.drop(1)) { apks ->
                try {
                    mounter.mount(app.packageName, apks)
                } catch (error: SdkError) {
                    // The build mounts only over the original it was made from, so that goes in first.
                    if (error.problem !is Problem.InstalledAppDiffers && error.problem !is Problem.AppNotInstalled) throw error
                    withApkSet(app.sourceApkPath ?: app.apkPath, app.sourceSplitPaths) { mounter.install(app.packageName, it) }
                    mounter.mount(app.packageName, apks)
                }
            }
            patchedApps.markInstalled(app.key, app.packageName)
            notices.post(Notice.AppMounted)
        } != null

    suspend fun unmount(packageName: String): Boolean =
        notices.attempt {
            checkNotNull(mounter).unmount(packageName)
            patchedApps.markInstalled(PatchedAppKey(packageName, InstallMethod.MOUNT), null)
            notices.post(Notice.AppUnmounted)
        } != null

    /** Forgets the patched build and deletes it, unmounting it first. It finishes even when the page that started it closes. */
    suspend fun remove(key: PatchedAppKey): Boolean = withContext(NonCancellable) {
        val unmounted = key.installMethod != InstallMethod.MOUNT || mounter == null || unmount(key.packageName)
        unmounted && notices.attempt { patchedApps.remove(key) } != null
    }

    suspend fun isMounted(packageName: String): Boolean = notices.attempt { mounter?.isMounted(packageName) } == true

    suspend fun share(artifact: PlatformFile) {
        if (notices.attempt { artifactAction.share(artifact) } == false) save(artifact)
    }

    fun open(packageName: String) {
        runCatching { checkNotNull(installedApps).launch(packageName) }.onFailure(notices::error)
    }

    private suspend fun save(artifact: PlatformFile) {
        notices.attempt {
            val destination = FileKit.openFileSaver(
                suggestedName = artifact.name.removeSuffix(".apk"),
                defaultExtension = if (artifact.isDirectory()) "apks" else "apk",
            ) ?: return@attempt
            exportArtifact(artifact, destination)
            notices.post(Notice.Saved(destination.name))
        }
    }

    private suspend fun <T> withApkSet(apkPath: String, splitPaths: List<String>, block: suspend (ApkSet) -> T): T =
        withContext(Dispatchers.IO) { openApkArchive(apkPath, splitPaths) }.use { block(withContext(Dispatchers.IO) { it.apkSet() }) }
}
