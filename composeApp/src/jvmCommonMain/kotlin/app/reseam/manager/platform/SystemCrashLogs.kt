package app.reseam.manager.platform

import app.reseam.manager.data.CrashKind

data class LoggedCrash(val kind: CrashKind, val atEpochMs: Long, val pid: Int, val process: String, val trace: String)

/** What Android logged about every app's crashes and ANRs, which only root can read. */
fun interface SystemCrashLogs {
    /** What was logged after [epochMs], oldest first. */
    suspend fun after(epochMs: Long): List<LoggedCrash>
}
