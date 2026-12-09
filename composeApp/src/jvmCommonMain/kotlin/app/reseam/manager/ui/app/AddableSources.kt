package app.reseam.manager.ui.app

import app.reseam.manager.AppGraph
import app.reseam.manager.data.CommunityBundle
import app.reseam.manager.data.bundles
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * The listed community sources not added yet, by name, for the patches that need a source the app's builds don't load.
 * Patches name the sources they need, so a name two listed sources share stands for neither.
 */
fun AppGraph.addableSources(): Flow<Map<String, CommunityBundle>> = combine(community.feed, bundles.bundles) { feed, added ->
    feed.bundles
        .filter { listed -> listed.listed && added.none { it.id == listed.publicKey } }
        .groupBy { it.name }
        .mapNotNull { (name, sources) -> sources.singleOrNull()?.let { name to it } }
        .toMap()
}
