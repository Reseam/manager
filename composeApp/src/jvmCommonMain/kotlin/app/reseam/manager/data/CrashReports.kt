package app.reseam.manager.data

import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.createDirectories
import io.github.vinceglb.filekit.delete
import io.github.vinceglb.filekit.div
import io.github.vinceglb.filekit.sink
import io.github.vinceglb.filekit.source
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Each build keeps its newest reports; a crash loop would otherwise fill the disk. */
private const val KeptPerBuild = 20

/** An ANR trace names its cause on this line; the exit description words it after what the user chose. */
private const val AnrSubject = "Subject: "

/** Android wraps most crashes (an activity failing to start, for one), so the root cause is the last one named. */
private const val CausedBy = "Caused by: "

@Serializable
enum class CrashKind { Java, Native, Anr }

/** A crash of a patched build, as lists show it. Its trace and log stay in a file of their own. */
@Serializable
data class CrashReport(
    val id: String,
    val build: PatchedAppKey,
    val kind: CrashKind,
    val atEpochMs: Long,
    val process: String,
    val pid: Int,
    val versionName: String?,
    /** Unknown for a crash read from Android's logs. */
    val versionCode: Long?,
    /** The exception, signal or reason Android gave, empty when the trace has none. */
    val headline: String,
)

@Serializable
data class CrashDetail(val trace: String, val log: String? = null)

@Serializable
data class CrashLibrary(
    val reports: List<CrashReport> = emptyList(),
    /** What Android logged up to this time was already read, see [MountedCrashCollector]. */
    val logsReadUpTo: Long = 0,
)

/** A crash as it reaches Manager: sent by an installed build's runtime, or read from Android's logs for a mount. */
data class CrashDelivery(
    val kind: CrashKind,
    val atEpochMs: Long,
    val pid: Int,
    val process: String,
    val versionName: String?,
    val versionCode: Long?,
    val trace: String,
    val log: String?,
    val description: String?,
)

class CrashReportRepository(private val store: JsonStore<CrashLibrary>, private val directory: PlatformFile) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Newest first. */
    val reports: Flow<List<CrashReport>> = store.state.map { it.reports }

    val logsReadUpTo: Long get() = store.state.value.logsReadUpTo

    fun of(build: PatchedAppKey): Flow<List<CrashReport>> = reports.map { list -> list.filter { it.build == build } }

    fun find(id: String): Flow<CrashReport?> = reports.map { list -> list.firstOrNull { it.id == id } }

    suspend fun add(build: PatchedAppKey, delivery: CrashDelivery): CrashReport {
        val report = with(delivery) {
            CrashReport(UUID.randomUUID().toString(), build, kind, atEpochMs, process, pid, versionName, versionCode, headline())
        }
        withContext(Dispatchers.IO) {
            directory.createDirectories()
            detailFile(report.id).sink().buffered().use { it.writeString(json.encodeToString(CrashDetail.serializer(), CrashDetail(delivery.trace, delivery.log))) }
        }
        var dropped = emptyList<CrashReport>()
        store.update { library ->
            val reports = listOf(report) + library.reports
            dropped = reports.filter { it.build == build }.drop(KeptPerBuild)
            library.copy(reports = reports - dropped.toSet())
        }
        deleteDetails(dropped)
        return report
    }

    suspend fun detail(report: CrashReport): CrashDetail = withContext(Dispatchers.IO) {
        json.decodeFromString(CrashDetail.serializer(), detailFile(report.id).source().buffered().use { it.readString() })
    }

    suspend fun markLogsRead(upTo: Long) = store.update { it.copy(logsReadUpTo = upTo) }

    suspend fun remove(build: PatchedAppKey) = drop { it.build == build }

    suspend fun retain(builds: Set<PatchedAppKey>) = drop { it.build !in builds }

    private suspend fun drop(predicate: (CrashReport) -> Boolean) {
        val dropped = store.state.value.reports.filter(predicate)
        if (dropped.isEmpty()) return
        store.update { library -> library.copy(reports = library.reports - dropped.toSet()) }
        deleteDetails(dropped)
    }

    private suspend fun deleteDetails(reports: List<CrashReport>) = withContext(Dispatchers.IO) {
        reports.forEach { detailFile(it.id).delete(mustExist = false) }
    }

    private fun detailFile(id: String) = directory / "$id.json"
}

private fun CrashDelivery.headline(): String {
    val lines = trace.lineSequence().map(String::trim).filter(String::isNotEmpty)
    val headline = when (kind) {
        CrashKind.Java -> lines.lastOrNull { it.startsWith(CausedBy) }?.removePrefix(CausedBy) ?: lines.firstOrNull()
        CrashKind.Native -> lines.firstNotNullOfOrNull { line -> line.indexOf("signal ").takeIf { it >= 0 }?.let(line::substring) } ?: lines.firstOrNull()
        CrashKind.Anr -> lines.firstOrNull { it.startsWith(AnrSubject) }?.removePrefix(AnrSubject) ?: description ?: lines.firstOrNull()
    }
    return headline.orEmpty()
}
