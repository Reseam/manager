package app.reseam.manager.platform

import app.reseam.manager.AppGraph
import app.reseam.manager.data.ManagerUpdatePhase
import app.reseam.manager.resources.Res
import app.reseam.manager.resources.notify_manager_update_body
import app.reseam.manager.resources.notify_manager_update_failed_title
import app.reseam.manager.resources.notify_manager_update_ready_body
import app.reseam.manager.resources.notify_update_failed_body
import app.reseam.manager.resources.update_available
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

/**
 * Updates Manager from the background check. Installing ends Manager's process, so it waits while a Manager screen
 * shows or work runs, checked again once the download is done; the screen offers the update itself. A Manager that
 * replaced this one says so when it starts.
 */
internal class BackgroundManagerUpdate(private val graph: AppGraph, private val notifications: UpdateNotifications) {
    private val managerUpdates = graph.managerUpdates

    suspend fun run(metered: Boolean) {
        val version = managerUpdates.update.value?.version ?: return
        if (!graph.settings.settings.value.autoUpdateManager || !notifications.enabled || metered) {
            return tell(version) {
                notifications.managerUpdate(getString(Res.string.update_available, version), getString(Res.string.notify_manager_update_body))
            }
        }
        if (!idle()) return
        managerUpdates.download()?.join()
        when {
            failed -> Unit
            managerUpdates.asksBeforeUpdates -> tell(version) {
                notifications.readyManagerUpdate(getString(Res.string.update_available, version), getString(Res.string.notify_manager_update_ready_body))
            }
            !idle() -> Unit
            else -> install(version)
        }
    }

    private suspend fun install(version: String) {
        graph.settings.update { it.copy(autoInstalledManager = version) }
        managerUpdates.install()?.join()
        if (!failed) return
        graph.settings.update { it.copy(autoInstalledManager = null) }
        tell(version) {
            notifications.managerUpdate(getString(Res.string.notify_manager_update_failed_title), getString(Res.string.notify_update_failed_body))
        }
    }

    private val failed: Boolean get() = managerUpdates.update.value?.phase is ManagerUpdatePhase.Failed

    private suspend fun idle(): Boolean = withContext(Dispatchers.Main) { graph.backgroundRun?.idle != false }

    /** Each version is told about once, whatever was said. */
    private suspend fun tell(version: String, post: suspend () -> Boolean) {
        if (graph.settings.settings.value.notifiedManagerUpdate == version) return
        if (post()) graph.settings.update { it.copy(notifiedManagerUpdate = version) }
    }
}
