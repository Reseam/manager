package app.reseam.manager.platform

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import app.reseam.manager.data.Installer
import io.github.vinceglb.filekit.PlatformFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val HelperAssets = "reseam-patches/helpers"
private const val BackTimeoutMillis = 5_000L

class AndroidHelperApps(private val context: Context, private val apkInstaller: AndroidInstaller, private val screen: ScreenState) : HelperApps {
    private val packages get() = context.packageManager

    override suspend fun neededBy(packageName: String, installer: Installer): List<HelperApp> {
        val needed = withContext(Dispatchers.IO) {
            packages.getResourcesForApplication(packageName).assets.list(HelperAssets).orEmpty().mapNotNull { carried(packageName, "$HelperAssets/$it") }
        }
        return if (needed.isEmpty() || userIsBack()) needed else needed.filter { it.installed && updatesUnasked(it, installer) }
    }

    override suspend fun install(helper: HelperApp, installer: Installer): ArtifactOutcome =
        context.withHelper(helper.carrier, helper.asset) { apkInstaller.run(PlatformFile(it), installer) }

    /** Null when the device has it, or something else under its name. Patches of others can carry apps too, which aren't Manager's to install. */
    private suspend fun carried(carrier: String, asset: String): HelperApp? = context.withHelperFile(carrier, asset) { file ->
        val own = context.ownSigners()
        val helper = packages.getPackageArchiveInfo(file.path, SignerFlags)?.takeIf { it.signers() == own } ?: return@withHelperFile null
        val installed = packages.packageInfoOrNull(helper.packageName, SignerFlags)
        if (installed != null && (installed.signers() != own || installed.version >= helper.version)) return@withHelperFile null
        val label = checkNotNull(helper.applicationInfo).apply { publicSourceDir = file.path }.let(packages::getApplicationLabel).toString()
        HelperApp(helper.packageName, label, helper.version, installed != null, carrier, asset)
    }

    /** Android can report an install before its prompt has closed. In the background nobody comes back. */
    private suspend fun userIsBack(): Boolean = withTimeoutOrNull(BackTimeoutMillis) { screen.inFront.first { it } } != null

    /** Android updates an app without asking only for whoever installed it. */
    private fun updatesUnasked(helper: HelperApp, installer: Installer): Boolean = when (installer) {
        Installer.Shizuku -> true
        Installer.OtherApp -> false
        Installer.Android -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !apkInstaller.asksBeforeUpdates(installer) &&
            packages.getInstallSourceInfo(helper.packageName).installingPackageName == context.packageName
    }

    private val PackageInfo.version get() = PackageInfoCompat.getLongVersionCode(this)
}

/** Runs [block] with a copy of the helper app [carrier] carries at [asset], which has to be signed by Reseam. */
internal suspend fun <T> Context.withHelper(carrier: String, asset: String, block: suspend (File) -> T): T = withHelperFile(carrier, asset) { file ->
    // Checked on Manager's own copy, which the app carrying it can't change afterwards.
    check(packageManager.getPackageArchiveInfo(file.path, SignerFlags)?.signers() == ownSigners()) { "The helper is not signed by Reseam" }
    block(file)
}

private suspend fun <T> Context.withHelperFile(carrier: String, asset: String, block: suspend (File) -> T): T {
    val file = withContext(Dispatchers.IO) { File.createTempFile("helper", ".apk", sharedFolder()) }
    return try {
        withContext(Dispatchers.IO) {
            packageManager.getResourcesForApplication(carrier).assets.open(asset).use { input -> file.outputStream().use(input::copyTo) }
        }
        block(file)
    } finally {
        file.delete()
    }
}

private fun Context.ownSigners(): Set<Signature> = packageManager.getPackageInfo(packageName, SignerFlags).signers()
