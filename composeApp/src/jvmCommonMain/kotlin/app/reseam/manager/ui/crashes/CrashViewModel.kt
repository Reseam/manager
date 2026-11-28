package app.reseam.manager.ui.crashes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.reseam.manager.AppGraph
import app.reseam.manager.data.CrashReport
import app.reseam.manager.data.PatchedApp
import app.reseam.manager.ui.saveText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface CrashState {
    data object Loading : CrashState
    data object Gone : CrashState
    data class Failed(val error: Throwable) : CrashState

    /** The trace and log split into lines, which the page lays out lazily: a log can run to thousands. */
    data class Loaded(val app: PatchedApp, val report: CrashReport, val trace: List<String>, val log: List<String>?) : CrashState
}

@OptIn(ExperimentalCoroutinesApi::class)
class CrashViewModel(private val graph: AppGraph, id: String) : ViewModel() {
    val canShare: Boolean = graph.reportShare != null

    val state: StateFlow<CrashState> = graph.crashReports.find(id).mapLatest { report ->
        val app = report?.let { graph.patchedApps.find(it.build).first() } ?: return@mapLatest CrashState.Gone
        try {
            val detail = graph.crashReports.detail(report)
            withContext(Dispatchers.Default) { CrashState.Loaded(app, report, detail.trace.trimEnd().lines(), detail.log?.trimEnd()?.lines()) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            CrashState.Failed(error)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CrashState.Loading)

    /** The debug report ending with this crash, which tells what was patched along with what went wrong. */
    suspend fun report(): String {
        val loaded = state.value as CrashState.Loaded
        return graph.debugReports.of(loaded.app, loaded.report)
    }

    fun share() {
        val loaded = state.value as? CrashState.Loaded ?: return
        viewModelScope.launch {
            graph.notices.attempt {
                val name = "reseam-crash-${loaded.app.packageName}"
                graph.reportShare?.share("$name.txt", report()) ?: graph.notices.saveText(name, ::report)
            }
        }
    }
}
