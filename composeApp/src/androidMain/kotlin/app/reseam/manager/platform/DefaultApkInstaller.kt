package app.reseam.manager.platform

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import app.reseam.manager.data.exportArtifact
import app.reseam.manager.sdk.openApkArchive
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.name
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal const val ApkMimeType = "application/vnd.android.package-archive"

/** The split set [artifact] as one `.apks` file other apps can open. */
internal suspend fun Context.splitArchive(artifact: PlatformFile): File {
    val file = sharedFolder().resolve("${artifact.name}.apks")
    exportArtifact(artifact, PlatformFile(file))
    return file
}

class DefaultApkInstaller(private val context: Context) {
    /** Opens [artifact], made of [apks], as [install] does. */
    suspend fun install(artifact: PlatformFile, apks: List<File>): ArtifactOutcome? {
        apks.singleOrNull()?.let { return install(it) }
        val base = withContext(Dispatchers.IO) {
            openApkArchive(apks.first().path, apks.drop(1).map { it.path }).use { File(it.basePath) }
        }
        val archive = context.splitArchive(artifact)
        return install(archive, base).also { if (it == null) archive.delete() }
    }

    /**
     * Opens [file], an APK or a split set as one `.apks` file, in the user's installer app and waits for the app to
     * install from it. [base] is the APK the installed app must match. Null when no app opens the file.
     */
    private suspend fun install(file: File, base: File = file): ArtifactOutcome? {
        val type = if (file.extension == "apks") "application/octet-stream" else ApkMimeType
        val archive = checkNotNull(context.packageManager.getPackageArchiveInfo(base.path, SignerFlags)) {
            "The patched APK could not be read"
        }
        val signers = archive.signers()
        check(signers.isNotEmpty()) { "The patched APK has no signing certificates" }
        val installed = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.data?.schemeSpecificPart != archive.packageName) return
                val current = runCatching { context.packageManager.getPackageInfo(archive.packageName, SignerFlags) }.getOrNull() ?: return
                if (PackageInfoCompat.getLongVersionCode(current) == PackageInfoCompat.getLongVersionCode(archive) &&
                    current.signers() == signers
                ) installed.complete(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.artifacts", file)
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
            } catch (_: ActivityNotFoundException) {
                return null
            }
            return if (withTimeoutOrNull(120_000L) { installed.await() } != null) {
                ArtifactOutcome.Installed(archive.packageName)
            } else {
                ArtifactOutcome.OpenedInstaller
            }
        } finally {
            context.unregisterReceiver(receiver)
        }
    }
}
