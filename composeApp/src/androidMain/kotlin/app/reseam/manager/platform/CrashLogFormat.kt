package app.reseam.manager.platform

import app.reseam.manager.data.CrashKind
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Matches what the engine's runtime sends, so reports read either way look alike. */
private const val TraceLimit = 64 * 1024

private data class LogEntry(val atEpochMs: Long, val pid: Int, val tag: String, val message: String)

private val LogLine = Regex("""^\s*(\d+)\.(\d{3})\s+(\d+)\s+\d+\s+[VDIWEF]\s+(.*?)\s*: ?(.*)$""")
private val JavaProcess = Regex("""^Process: (.+), PID: (\d+)$""")
private val NativeProcess = Regex("""^pid: (\d+), tid: \d+, name: .*>>> (.+) <<<$""")
private val AnrProcess = Regex("""^----- pid (\d+) at (\d{4}-\d\d-\d\d) (\d\d:\d\d:\d\d)(?:\.(\d+))?([+-]\d{4})? -----$""", RegexOption.MULTILINE)
private val CmdLine = Regex("""^Cmd line: (.+)$""", RegexOption.MULTILINE)

/**
 * The Java crashes (AndroidRuntime's FATAL EXCEPTION, logged by the crashing process) and native ones (crash_dump's
 * DEBUG tombstone) in `logcat -b crash -d -v epoch` output. Crashes at the same moment interleave, so each logging
 * process's lines are read apart.
 */
internal fun crashBufferCrashes(log: String): List<LoggedCrash> = log.lineSequence()
    .mapNotNull { line -> LogLine.matchEntire(line)?.destructured?.let { (seconds, ms, pid, tag, message) -> LogEntry(seconds.toLong() * 1000 + ms.toInt(), pid.toInt(), tag, message) } }
    .groupBy { it.pid to it.tag }
    .flatMap { (logger, entries) ->
        when (logger.second) {
            "AndroidRuntime" -> entries.blocks("FATAL EXCEPTION").mapNotNull(::javaCrash)
            "DEBUG" -> entries.blocks("*** *** ***").mapNotNull(::nativeCrash)
            else -> emptyList()
        }
    }

/** The ANR an `/data/anr` trace file records: the process it dumps first is the one that stopped responding. */
internal fun anrTraceCrash(trace: String): LoggedCrash? {
    val dump = AnrProcess.find(trace) ?: return null
    val process = CmdLine.find(trace, dump.range.last)?.groupValues?.get(1) ?: return null
    val (pid, date, time, fraction, offset) = dump.destructured
    val zone = if (offset.isEmpty()) ZoneId.systemDefault() else ZoneOffset.of(offset)
    val atEpochMs = LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli() + fraction.padEnd(3, '0').take(3).toLong()
    return LoggedCrash(CrashKind.Anr, atEpochMs, pid.toInt(), process, trace.capped())
}

private fun List<LogEntry>.blocks(start: String): List<List<LogEntry>> =
    indices.filter { this[it].message.startsWith(start) }.let { starts -> starts.zip(starts.drop(1) + size) { from, to -> subList(from, to) } }

private fun javaCrash(block: List<LogEntry>): LoggedCrash? {
    val (process, pid) = block.getOrNull(1)?.let { JavaProcess.matchEntire(it.message) }?.destructured ?: return null
    return LoggedCrash(CrashKind.Java, block.first().atEpochMs, pid.toInt(), process, block.drop(2).joinToString("\n") { it.message }.capped())
}

private fun nativeCrash(block: List<LogEntry>): LoggedCrash? {
    val (pid, process) = block.firstNotNullOfOrNull { NativeProcess.matchEntire(it.message) }?.destructured ?: return null
    return LoggedCrash(CrashKind.Native, block.first().atEpochMs, pid.toInt(), process, block.joinToString("\n") { it.message }.capped())
}

private fun String.capped(): String = if (length <= TraceLimit) this else "${take(TraceLimit)}\n… truncated (${length - TraceLimit} chars)"
