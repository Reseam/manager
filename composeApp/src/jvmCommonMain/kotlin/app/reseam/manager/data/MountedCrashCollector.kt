package app.reseam.manager.data

import app.reseam.manager.platform.LoggedCrash
import app.reseam.manager.platform.SystemCrashLogs
import app.reseam.sdk.InstallMethod
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Mounted builds keep the original app's manifest, so on Android 11+ they can't see Manager's provider to report their
 * own crashes. Manager reads what Android logged about them instead, with the root their mount already takes.
 */
class MountedCrashCollector(private val logs: SystemCrashLogs, private val patchedApps: PatchedAppRepository, private val crashReports: CrashReportRepository) {
    private val collecting = Mutex()

    /** Adds what was logged since the last read, and returns the new reports with their builds. */
    suspend fun collect(): List<Pair<PatchedApp, CrashReport>> = collecting.withLock {
        val mounted = patchedApps.apps.first().filter { it.installMethod == InstallMethod.MOUNT }
        if (mounted.isEmpty()) return@withLock emptyList()
        val logged = logs.after(crashReports.logsReadUpTo)
        val added = logged.mapNotNull { crash ->
            mounted.firstOrNull { crash.ranIn(it) }?.let { app -> app to crashReports.add(app.key, crash.delivery(app)) }
        }
        logged.lastOrNull()?.let { crashReports.markLogsRead(it.atEpochMs) }
        added
    }
}

/** An app's processes are its package, or the package followed by `:name`. */
private fun LoggedCrash.ranIn(app: PatchedApp) = process == app.packageName || process.startsWith("${app.packageName}:")

private fun LoggedCrash.delivery(app: PatchedApp) =
    CrashDelivery(kind, atEpochMs, pid, process, app.versionName, versionCode = null, trace = trace, log = null, description = null)
