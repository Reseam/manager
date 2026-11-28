package app.reseam.manager.platform

private const val CrashBuffer = "logcat -b crash -d -v epoch\n"
private const val AnrFiles = "for f in /data/anr/*; do [ -f \"\$f\" ] && stat -c '%Y %n' \"\$f\"; done; true\n"

class RootCrashLogs : SystemCrashLogs {
    override suspend fun after(epochMs: Long): List<LoggedCrash> =
        (crashBufferCrashes(root(CrashBuffer)) + anrTraces(since = epochMs).mapNotNull(::anrTraceCrash))
            .filter { it.atEpochMs > epochMs }
            .sortedBy { it.atEpochMs }

    /** Files are dated to the second, so one written in the same second as [since] is read again and [after] drops it. */
    private suspend fun anrTraces(since: Long): List<String> = root(AnrFiles).lines()
        .mapNotNull { line -> line.split(' ', limit = 2).takeIf { it.size == 2 } }
        .filter { (modified) -> modified.toLong() >= since / 1000 }
        .map { (_, path) -> root("cat '$path'\n") }

    private suspend fun root(script: String): String = runAsRoot("sh", script) { it.readBytes().decodeToString() }
}
