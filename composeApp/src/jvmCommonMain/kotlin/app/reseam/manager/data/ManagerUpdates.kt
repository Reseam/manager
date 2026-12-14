package app.reseam.manager.data

import app.reseam.manager.ManagerVersion
import app.reseam.manager.platform.ManagerInstaller
import app.reseam.manager.platform.Transfer
import app.reseam.manager.platform.atomicMove
import app.reseam.manager.platform.httpDownload
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.createDirectories
import io.github.vinceglb.filekit.delete
import io.github.vinceglb.filekit.div
import io.github.vinceglb.filekit.exists
import io.github.vinceglb.filekit.list
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ManagerUpdatePhase {
    data object Available : ManagerUpdatePhase
    data class Downloading(val transfer: Transfer) : ManagerUpdatePhase
    data object Installing : ManagerUpdatePhase
    data class Failed(val error: Exception) : ManagerUpdatePhase
}

data class ManagerUpdate(val version: String, val releaseUrl: String, val phase: ManagerUpdatePhase = ManagerUpdatePhase.Available)

class ManagerUpdater(
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val directory: PlatformFile,
    private val installer: ManagerInstaller?,
) {
    private val current = MutableStateFlow<ManagerUpdate?>(null)
    val update: StateFlow<ManagerUpdate?> = current.asStateFlow()

    val installable: Boolean get() = installer != null

    /** Whether installing asks the user first, so a check in the background can only get the update ready. */
    val asksBeforeUpdates: Boolean get() = installer?.asksBeforeUpdates == true

    private var installing: Job? = null

    suspend fun check(): ManagerUpdate? {
        val chosen = settings.settings.value
        val release = runCatching { fetchManagerReleases(chosen.serverUrl) }.getOrNull()
            ?.firstOrNull { chosen.managerPrereleases || !it.prerelease } ?: return null
        if (isNewerVersion(release.version, ManagerVersion)) {
            return current.updateAndGet { it?.takeIf { it.version == release.version } ?: ManagerUpdate(release.version, release.downloadUrl) }
        }
        current.value = null
        withContext(Dispatchers.IO) { if (directory.exists()) directory.list().forEach { it.delete(mustExist = false) } }
        return null
    }

    /** Downloads the update unless it already is, and hands it to the system installer. */
    fun install(): Job? = start { installer, update ->
        val file = downloaded(installer, update)
        current.value = update.copy(phase = ManagerUpdatePhase.Installing)
        installer.install(file)
    }

    /** Downloads the update for an install the user starts later. */
    fun download(): Job? = start { installer, update -> downloaded(installer, update) }

    /** One job at a time: a second call while one runs returns that one. Its outcome shows in [update]. */
    private fun start(work: suspend (ManagerInstaller, ManagerUpdate) -> Unit): Job? {
        val update = current.value ?: return null
        val installer = installer ?: return null
        installing?.takeIf { it.isActive }?.let { return it }
        return scope.launch {
            try {
                work(installer, update)
                current.value = update
            } catch (cancelled: CancellationException) {
                current.value = update
                throw cancelled
            } catch (error: Exception) {
                current.value = update.copy(phase = ManagerUpdatePhase.Failed(error))
            }
        }.also { installing = it }
    }

    private suspend fun downloaded(installer: ManagerInstaller, update: ManagerUpdate): PlatformFile {
        val name = installer.fileName(update.version)
        val file = directory / name
        if (file.exists()) return file
        val staged = directory / "$name.part"
        try {
            current.value = update.copy(phase = ManagerUpdatePhase.Downloading(Transfer(0, null)))
            withContext(Dispatchers.IO) { directory.createDirectories() }
            httpDownload(releaseFileUrl(settings.settings.value.serverUrl, update.version, name), staged) { current.value = update.copy(phase = ManagerUpdatePhase.Downloading(it)) }
            withContext(Dispatchers.IO) { staged.atomicMove(file) }
            return file
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { staged.delete(mustExist = false) }
        }
    }

    fun cancel() {
        installing?.cancel()
    }
}

private fun releaseFileUrl(serverUrl: String, version: String, name: String): String = "${serverUrl.trimEnd('/')}/manager/v$version/$name"
