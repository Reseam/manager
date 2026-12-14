package app.reseam.manager.ui

import app.reseam.manager.AppGraph
import app.reseam.manager.Notice
import app.reseam.manager.platform.LinkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LinkAsk(
    val packageName: String,
    val appName: String,
    val original: String?,
    val domain: String,
    val heldBy: String?,
    val heldByName: String?,
    val asRoot: Boolean,
)

class LinkOffer(private val scope: CoroutineScope, private val graph: AppGraph) {
    private val askingState = MutableStateFlow<LinkAsk?>(null)
    val asking: StateFlow<LinkAsk?> = askingState.asStateFlow()

    fun check(installedAs: String, original: String) {
        scope.launch { ask(installedAs, label(installedAs), original.takeIf { it != installedAs }, firstTime = true) }
    }

    fun recheck() {
        val current = askingState.value ?: return
        scope.launch { ask(current.packageName, current.appName, current.original, firstTime = false, current.asRoot) }
    }

    fun accept() {
        val current = askingState.value ?: return
        val links = graph.linkHandling ?: return
        if (!current.asRoot) return links.openSettings(current.heldBy ?: current.packageName)
        scope.launch {
            graph.notices.attempt { links.openAsRoot(current.packageName, current.heldBy) }
            ask(current.packageName, current.appName, current.original, firstTime = false, asRoot = false)
        }
    }

    fun dismiss() {
        askingState.value = null
    }

    private suspend fun ask(packageName: String, appName: String, original: String?, firstTime: Boolean, asRoot: Boolean = rootAllowed()) {
        val links = graph.linkHandling ?: return
        val state = graph.notices.attempt { links.state(packageName, original) } ?: return
        if (state.opening) {
            askingState.value = null
            if (!firstTime) graph.notices.post(Notice.LinksOpened(appName))
            return
        }
        val heldByName = state.heldBy?.let { label(it) }
        askingState.value = LinkAsk(packageName, appName, original, state.representative(), state.heldBy, heldByName, asRoot)
    }

    private suspend fun label(packageName: String): String =
        graph.installedApps?.query(listOf(packageName))?.firstOrNull()?.name ?: packageName

    private fun rootAllowed(): Boolean = graph.settings.settings.value.mountWithRoot && graph.mounter != null
}

private fun LinkState.representative(): String = domains.minWith(compareBy<String>({ it.count { c -> c == '.' } }, { it.length }, { it }))
