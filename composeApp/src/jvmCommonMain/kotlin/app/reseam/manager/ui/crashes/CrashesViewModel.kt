package app.reseam.manager.ui.crashes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.reseam.manager.AppGraph
import app.reseam.manager.data.CrashReport
import app.reseam.manager.data.PatchedAppKey
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CrashesViewModel(private val graph: AppGraph, private val build: PatchedAppKey) : ViewModel() {
    val name: StateFlow<String> = graph.patchedApps.find(build)
        .map { it?.name ?: build.packageName }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), build.packageName)

    /** Null until read. */
    val reports: StateFlow<List<CrashReport>?> = graph.crashReports.of(build).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun deleteAll() {
        viewModelScope.launch { graph.notices.attempt { graph.crashReports.remove(build) } }
    }
}
