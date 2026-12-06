package app.reseam.manager.data

import app.reseam.manager.platform.atomicMove
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.absolutePath
import io.github.vinceglb.filekit.copyTo
import io.github.vinceglb.filekit.createDirectories
import io.github.vinceglb.filekit.delete
import io.github.vinceglb.filekit.div
import io.github.vinceglb.filekit.exists
import io.github.vinceglb.filekit.list
import io.github.vinceglb.filekit.size
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
enum class SavedApkOrigin { Download, File, Installed }

@Serializable
data class SourceBuild(val source: String, val id: String)

@Serializable
data class SavedApk(
    val id: String,
    val packageName: String?,
    val name: String,
    val versionName: String?,
    val path: String,
    val iconPath: String? = null,
    val sizeBytes: Long,
    val origin: SavedApkOrigin,
    val sourceBuild: SourceBuild? = null,
    val savedAtEpochMs: Long,
)

val SavedApk.identity: AppIdentity get() = AppIdentity(name, packageName, versionName, iconPath)

@Serializable
data class SavedApkLibrary(val apks: List<SavedApk> = emptyList())

fun List<SavedApk>.preferredFor(packageName: String, recommended: String?): SavedApk? =
    filter { it.packageName == packageName && (recommended == null || it.versionName == recommended) }.maxByOrNull { it.savedAtEpochMs }

@OptIn(ExperimentalTime::class, ExperimentalUuidApi::class)
class SavedApkRepository(
    private val store: JsonStore<SavedApkLibrary>,
    private val directory: PlatformFile,
    private val identities: AppIdentityReader,
) {
    private val staging = directory / "staging"
    private val icons = directory / "icons"

    val apks: Flow<List<SavedApk>> = store.state.map { it.apks }

    fun find(id: String): SavedApk? = store.state.value.apks.firstOrNull { it.id == id }

    fun downloaded(build: SourceBuild): SavedApk? = store.state.value.apks.firstOrNull { it.sourceBuild == build }

    /**
     * Saves an APK in place of the app's other saved ones, so each app keeps one. The engine tells containers apart by
     * extension, so staging keeps the real one.
     */
    suspend fun save(extension: String, origin: SavedApkOrigin, sourceBuild: SourceBuild? = null, write: suspend (PlatformFile) -> Unit): SavedApk {
        val id = Uuid.random().toString()
        val staged = staging / "$id.$extension"
        withContext(Dispatchers.IO) { staging.createDirectories() }
        try {
            write(staged)
            val identity = identities.read(staged.absolutePath())
            val file = directory / "$id.$extension"
            val icon = identity.iconPath?.let { icons / id }
            withContext(Dispatchers.IO) {
                staged.atomicMove(file)
                if (icon != null) {
                    icons.createDirectories()
                    PlatformFile(identity.iconPath).copyTo(icon)
                }
            }
            val saved = SavedApk(
                id = id,
                packageName = identity.packageName,
                name = identity.name,
                versionName = identity.versionName,
                path = file.absolutePath(),
                iconPath = icon?.absolutePath(),
                sizeBytes = file.size(),
                origin = origin,
                sourceBuild = sourceBuild,
                savedAtEpochMs = Clock.System.now().toEpochMilliseconds(),
            )
            val replaced = store.state.value.apks.filter { saved.packageName != null && it.packageName == saved.packageName }
            store.update { library -> library.copy(apks = library.apks.filterNot { it in replaced } + saved) }
            replaced.forEach { deleteFiles(it) }
            return saved
        } catch (error: Exception) {
            withContext(Dispatchers.IO) { staged.delete(mustExist = false) }
            throw error
        }
    }

    suspend fun remove(id: String) {
        val apk = store.state.value.apks.firstOrNull { it.id == id } ?: return
        deleteFiles(apk)
        store.update { library -> library.copy(apks = library.apks - apk) }
    }

    /** Each app keeps its newest saved APK; libraries saved before that rule can hold more. */
    suspend fun dropSuperseded() {
        val superseded = store.state.value.apks.filter { it.packageName != null }.groupBy { it.packageName }.values
            .flatMap { apks -> apks.sortedByDescending { it.savedAtEpochMs }.drop(1) }
        if (superseded.isEmpty()) return
        store.update { library -> library.copy(apks = library.apks - superseded.toSet()) }
        superseded.forEach { deleteFiles(it) }
    }

    /** Saved APKs whose file is gone, so apps fall back to their listing for name and icon. */
    suspend fun dropMissing() {
        val missing = withContext(Dispatchers.IO) { store.state.value.apks.filterNot { PlatformFile(it.path).exists() } }
        if (missing.isEmpty()) return
        store.update { library -> library.copy(apks = library.apks - missing.toSet()) }
        missing.forEach { deleteFiles(it) }
    }

    suspend fun clearStaging() = withContext(Dispatchers.IO) {
        if (staging.exists()) staging.list().forEach { it.delete(mustExist = false) }
    }

    private suspend fun deleteFiles(apk: SavedApk) = withContext(Dispatchers.IO) {
        PlatformFile(apk.path).delete(mustExist = false)
        apk.iconPath?.let { PlatformFile(it).delete(mustExist = false) }
    }
}
