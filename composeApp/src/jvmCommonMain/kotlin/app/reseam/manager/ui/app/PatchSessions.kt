package app.reseam.manager.ui.app

import app.reseam.manager.AppGraph
import app.reseam.manager.data.AppSource

class PatchSessions(private val graph: AppGraph) {
    private val open = mutableMapOf<String, PatchSession>()

    fun get(packageName: String, picked: AppSource? = null): PatchSession =
        open[packageName]?.also { session -> picked?.let(session::choose) } ?: PatchSession(graph, packageName, picked).also { open[packageName] = it }

    fun retain(packageNames: Set<String>) {
        open.keys.filterNot { it in packageNames }.forEach { open.remove(it)?.close() }
    }
}
