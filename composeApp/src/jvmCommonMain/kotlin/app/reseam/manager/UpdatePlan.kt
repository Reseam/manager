package app.reseam.manager

import app.reseam.manager.data.AndroidFit
import app.reseam.manager.data.AndroidRequirementLibrary
import app.reseam.manager.data.AndroidRequirements
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.BundleRepository
import app.reseam.manager.data.PatchedApp
import app.reseam.manager.data.SavedApk
import app.reseam.manager.data.SettingsRepository
import app.reseam.manager.data.VersionOption
import app.reseam.manager.data.versionOptions
import app.reseam.manager.platform.InstalledApp
import app.reseam.sdk.AppVersion
import app.reseam.sdk.BuildRecord
import app.reseam.sdk.ChangesRequest
import app.reseam.sdk.InstallMethod
import app.reseam.sdk.PatchMetadata
import app.reseam.sdk.changes
import app.reseam.sdk.compareAppVersions
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.exists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The update each patched app gets from one round's patches, saved APKs, newest builds and Android requirements. */
internal class UpdatePlan(
    private val bundles: BundleRepository,
    private val settings: SettingsRepository,
    private val requirements: AndroidRequirements,
    private val patches: Map<String, List<PatchMetadata>>,
    private val saved: List<SavedApk>,
    private val newest: Map<String, String>,
    private val known: AndroidRequirementLibrary,
) {
    suspend fun updateFor(app: PatchedApp, original: InstalledApp?): AppUpdate? {
        val versionName = app.versionName ?: return null
        val options = versionOptions(patches, app.packageName, bundles.official?.id, app.unusedBundles)
        if (app.followsOriginal) {
            val installed = original?.versionName ?: return null
            if (!settings.settings.value.allowIncompatiblePatches && options.excludes(AppVersion(installed, null))) {
                return newer(app, AppVersion(installed, null), options)
            }
            if (installed != versionName) return offer(AppUpdate(app, AppSource.Installed(installed), UpdateReason.Original(installed)), editor(app, installed))
            return patchUpdate(app, versionName)
        }
        val newer = newer(app, app.version, options)
        // A newer version the patches fail on still leaves patch changes for the version the app has.
        if (newer != null && !newer.held) return newer
        return patchUpdate(app, versionName) ?: newer
    }

    /** Older than [than] too, once the patches no longer take [than]. */
    private fun newer(app: PatchedApp, than: AppVersion, options: List<VersionOption>): AppUpdate? {
        val option = requirements.fit(app.packageName, options, known).first()
        if (option.android is AndroidFit.Needs) return null
        val target = option.version ?: newest[app.packageName]?.let { AppVersion(it, null) } ?: return null
        val name = target.name ?: return null
        if (compareAppVersions(target, than) <= 0 && !(options.excludes(than) && name != than.name)) return null
        return offer(AppUpdate(app, AppSource.Download(name, app.downloadSite), UpdateReason.Version(name)), editor(app, name))
    }

    private suspend fun patchUpdate(app: PatchedApp, versionName: String): AppUpdate? {
        val editor = editor(app, versionName)
        if (!patchesChanged(app, editor)) return null
        return offer(AppUpdate(app, currentSource(app), UpdateReason.Patches), editor)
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

    private fun editor(app: PatchedApp, versionName: String?): PatchEditor =
        PatchEditor.of(app, patches, versionName, settings.settings.value.allowIncompatiblePatches)

    /** The copy the app was patched from, when Manager still has it; otherwise the same version, downloaded. */
    private suspend fun currentSource(app: PatchedApp): AppSource {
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
internal val PatchedApp.followsOriginal: Boolean
    get() = installMethod == InstallMethod.MOUNT || (source is AppSource.Installed && installedAs != packageName)

/** The app's patches name the versions they take, and [version] is not one of them. */
private fun List<VersionOption>.excludes(version: AppVersion): Boolean =
    any { it.version != null } && none { option ->
        option.version?.let { it.name == version.name || (it.code != null && it.code == version.code) } ?: (option.patchCount > 0)
    }

internal val PatchedApp.version: AppVersion get() = AppVersion(versionName, record?.app?.versionCode)
