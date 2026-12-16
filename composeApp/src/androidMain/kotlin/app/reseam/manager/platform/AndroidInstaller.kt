package app.reseam.manager.platform

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import app.reseam.manager.data.Failure
import app.reseam.manager.data.Installer
import app.reseam.manager.data.exportArtifact
import app.reseam.manager.sdk.openApkArchive
import app.reseam.sdk.writeApks
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.exists
import io.github.vinceglb.filekit.isDirectory
import io.github.vinceglb.filekit.list
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.path
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val PlayProtectConsent = "package_verifier_user_consent"

private const val ResultTimeoutMillis = 120_000L

/** How long a prompt the system was asked to open may take to cover Manager. */
private const val PromptTimeoutMillis = 5_000L

class AndroidInstaller(private val context: Context, private val screen: ScreenState) : ArtifactAction {
    override val kind = ArtifactAction.Kind.Install

    /** The sessions this process waits on; any other session of Manager's is one an earlier wait left behind. */
    private val waiting = mutableSetOf<Int>()

    override suspend fun run(artifact: PlatformFile, installer: Installer): ArtifactOutcome {
        if (!artifact.exists()) throw Failure.OutputMissing()
        val apks = if (artifact.isDirectory()) {
            artifact.list().map { File(it.path) }.filter { it.extension.equals("apk", ignoreCase = true) }
        } else {
            listOf(File(artifact.path))
        }
        if (apks.isEmpty()) throw Failure.OutputMissing()
        if (installer == Installer.OtherApp) openInOtherApp(artifact, apks)?.let { return it }
        return when {
            installer == Installer.Shizuku -> installThroughShizuku(apks)
            context.canInstallApps() -> install(artifact, apks)
            else -> {
                context.startActivity(context.installSettings().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                ArtifactOutcome.PermissionRequested
            }
        }
    }

    /** A split set goes out as one `.apks` file, which split-aware installers open. */
    override suspend fun share(artifact: PlatformFile): Boolean {
        if (!artifact.exists()) throw Failure.OutputMissing()
        val file = if (artifact.isDirectory()) splitArchive(artifact) else File(artifact.path)
        context.shareFile(file, ApkMimeType)
        return true
    }

    private suspend fun openInOtherApp(artifact: PlatformFile, apks: List<File>): ArtifactOutcome? {
        val installer = DefaultApkInstaller(context)
        apks.singleOrNull()?.let { return installer.install(it) }
        val base = withContext(Dispatchers.IO) {
            openApkArchive(apks.first().path, apks.drop(1).map { it.path }).use { File(it.basePath) }
        }
        val archive = splitArchive(artifact)
        return installer.install(archive, base).also { if (it == null) archive.delete() }
    }

    private suspend fun splitArchive(artifact: PlatformFile): File {
        val file = context.sharedFolder().resolve("${artifact.name}.apks")
        exportArtifact(artifact, PlatformFile(file))
        return file
    }

    override suspend fun uninstall(packageName: String, installer: Installer): Boolean = withContext(Dispatchers.IO) {
        val packageInstaller = if (installer == Installer.Shizuku) ShizukuPackageInstaller.connect().installer else context.packageManager.packageInstaller
        awaitResult(ResultTimeoutMillis) { packageInstaller.uninstall(packageName, it) }?.status == PackageInstaller.STATUS_SUCCESS
    }

    /**
     * Android's own prompt asks before every install until Android 12. After, Play Protect still asks about every patched
     * build, since it can't have seen one before, unless its app scanning is off: an undocumented global, -1 when off.
     * Anything else counts as on.
     */
    override fun asksBeforeUpdates(installer: Installer): Boolean = when (installer) {
        Installer.Shizuku -> false
        Installer.OtherApp -> true
        Installer.Android -> Build.VERSION.SDK_INT < Build.VERSION_CODES.S || Settings.Global.getInt(context.contentResolver, PlayProtectConsent, 0) != -1
    }

    /**
     * Runs [start] with a status receiver and waits for the system to report back. Null when it never does, or when the
     * user can't see it ask: [startTimeoutMillis] pass without a prompt, or the prompt doesn't cover Manager.
     */
    private suspend fun awaitResult(startTimeoutMillis: Long, start: (IntentSender) -> Unit): InstallResult? {
        val action = "app.reseam.manager.install.${System.nanoTime()}"
        val install = PendingInstall()
        InstallResultReceiver.pending[action] = install
        try {
            val pending = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, InstallResultReceiver::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            start(pending.intentSender)
            return withTimeoutOrNull(ResultTimeoutMillis) {
                coroutineScope {
                    val unseen = launch { awaitUnseen(install, startTimeoutMillis) }
                    select<InstallResult?> {
                        install.result.onAwait { it }
                        unseen.onJoin { null }
                    }.also { unseen.cancel() }
                }
            }
        } finally {
            InstallResultReceiver.pending.remove(action)
        }
    }

    /** Returns once the user looks at Manager while the system should be asking them. */
    private suspend fun awaitUnseen(install: PendingInstall, startTimeoutMillis: Long) {
        if (withTimeoutOrNull(startTimeoutMillis) { install.prompt.await() } == null) {
            screen.inFront.first { it }
        } else if (withTimeoutOrNull(PromptTimeoutMillis) { screen.inFront.first { !it } } != null) {
            awaitCancellation()
        }
    }

    /**
     * A session opens the system confirmation directly, where a view intent can land on an OEM store's chooser. Some
     * phones never show that confirmation, which leaves the view intent.
     */
    private suspend fun install(artifact: PlatformFile, apks: List<File>): ArtifactOutcome =
        installInSession(apks) ?: (if (screen.inFront.value) openInOtherApp(artifact, apks) else null) ?: ArtifactOutcome.TimedOut

    private suspend fun installInSession(apks: List<File>): ArtifactOutcome? = withContext(Dispatchers.IO) {
        val silent = commit(apks, PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED) ?: return@withContext null
        // HyperOS aborts a silent update instead of asking.
        val result = if (silent.status == PackageInstaller.STATUS_FAILURE_ABORTED && !silent.prompted) {
            commit(apks, PackageInstaller.SessionParams.USER_ACTION_REQUIRED) ?: return@withContext null
        } else {
            silent
        }
        outcome(result, apks)
    }

    /** Sessions through Shizuku belong to the shell, whose other sessions may be an adb install, so none are swept. */
    private suspend fun installThroughShizuku(apks: List<File>): ArtifactOutcome = withContext(Dispatchers.IO) {
        val shizuku = ShizukuPackageInstaller.connect()
        val id = shizuku.createSession()
        try {
            write(id, apks, ResultTimeoutMillis, shizuku::openSession)?.let { outcome(it, apks) } ?: ArtifactOutcome.TimedOut
        } finally {
            abandonOpen(shizuku.installer, id)
        }
    }

    private fun outcome(result: InstallResult, apks: List<File>): ArtifactOutcome = when (result.status) {
        PackageInstaller.STATUS_SUCCESS -> ArtifactOutcome.Installed(checkNotNull(result.packageName) { "The installer reported success without a package name" })
        PackageInstaller.STATUS_FAILURE_ABORTED -> ArtifactOutcome.Cancelled
        else -> ArtifactOutcome.Failed(
            reason = when (result.status) {
                PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallFailure.Conflict
                PackageInstaller.STATUS_FAILURE_STORAGE -> InstallFailure.Storage
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallFailure.Incompatible
                // Android reports a downgrade under the same status as a broken APK.
                PackageInstaller.STATUS_FAILURE_INVALID -> if (result.legacyStatus == InstallFailedVersionDowngrade) InstallFailure.Downgrade else InstallFailure.Invalid
                PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallFailure.Blocked
                else -> InstallFailure.Other
            },
            detail = result.message,
            packageName = context.packageManager.getPackageArchiveInfo(apks.first().path, 0)?.packageName,
        )
    }

    /**
     * A session that never reaches a result stays open until abandoned, and Android refuses new sessions once an app holds
     * too many. So one the wait gives up on is abandoned, and so is any left open by an earlier run before a new one starts.
     */
    private suspend fun commit(apks: List<File>, userAction: Int): InstallResult? {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        // Honored only when Manager updates itself or an app it installed; every other install still asks.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.setRequireUserAction(userAction)
        val id = synchronized(waiting) {
            installer.mySessions.filter { it.sessionId !in waiting }.forEach { abandon(installer, it.sessionId) }
            installer.createSession(params).also { waiting += it }
        }
        try {
            return write(id, apks, startTimeout(apks), installer::openSession)
        } finally {
            synchronized(waiting) { waiting -= id }
            abandonOpen(installer, id)
        }
    }

    private suspend fun write(id: Int, apks: List<File>, startTimeoutMillis: Long, open: (Int) -> PackageInstaller.Session): InstallResult? = awaitResult(startTimeoutMillis) { sender ->
        val session = open(id)
        try {
            session.writeApks(apks)
            session.commit(sender)
        } finally {
            runCatching { session.close() }
        }
    }

    /** The system reads and checks every APK before it asks, which takes longer the larger they are. */
    private fun startTimeout(apks: List<File>): Long = 15_000L + apks.sumOf { it.length() } / 2_000

    private fun abandonOpen(installer: PackageInstaller, id: Int) {
        if (installer.getSessionInfo(id) != null) abandon(installer, id)
    }

    /** The session can finish on its own between the check and this call, which then has nothing to abandon. */
    private fun abandon(installer: PackageInstaller, id: Int) {
        runCatching { installer.abandonSession(id) }
    }
}
