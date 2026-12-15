package app.reseam.manager.platform

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal const val ApkMimeType = "application/vnd.android.package-archive"

class DefaultApkInstaller(private val context: Context) {
    /**
     * Opens [file], an APK or a split set as one `.apks` file, in the user's installer app and waits for the app to
     * install from it. [base] is the APK the installed app must match. Null when no app opens the file.
     */
    suspend fun install(file: File, base: File = file): ArtifactOutcome? {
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
