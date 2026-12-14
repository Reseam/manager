package app.reseam.manager.ui.app

import app.reseam.manager.AppGraph
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.SiteListings
import app.reseam.manager.data.VersionOption
import app.reseam.manager.data.preferredFor
import app.reseam.manager.data.versionOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** The APK a run starts from: the recommended one, following the sources the app uses, until the user picks one. */
class ApkChoice(scope: CoroutineScope, private val graph: AppGraph, private val packageName: String, picked: AppSource?, unusedSources: Flow<Set<String>>) {
    val versions: StateFlow<List<VersionOption>> = combine(graph.bundles.active.filterNotNull(), unusedSources, graph.androidRequirements.known) { patches, unused, known ->
        graph.androidRequirements.fit(packageName, versionOptions(patches, packageName, graph.bundles.official?.id, unused), known)
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val sourceState = MutableStateFlow(picked)

    val source: StateFlow<AppSource?> = sourceState.asStateFlow()

    /** What each download site has of the app; null while they're asked. */
    val listings: StateFlow<SiteListings?> = flow { emit(graph.notices.attempt { graph.apkSources.listings(packageName) } ?: SiteListings(emptyMap())) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch {
            versions.map { options -> options.mapNotNull { it.versionName } }.distinctUntilChanged()
                .collectLatest { names -> graph.androidRequirements.check(packageName, names) }
        }
        scope.launch {
            val lastSite = graph.patchedApps.latest(packageName)?.downloadSite
            var recommended: AppSource? = null
            combine(versions.filter { it.isNotEmpty() }.map { it.first().versionName }, listings) { version, listings -> version to listings }
                .map { (version, listings) ->
                    graph.savedApks.apks.first().preferredFor(packageName, version)?.let { AppSource.Saved(it.id, it.versionName) }
                        ?: AppSource.Download(version, listings?.best(version, lastSite)?.takeIf { it != listings.site(lastSite) }?.id ?: lastSite)
                }
                .distinctUntilChanged()
                .takeWhile { sourceState.compareAndSet(recommended, it) }
                .collect { recommended = it }
        }
        scope.launch {
            graph.savedApks.apks.collect { apks ->
                val saved = sourceState.value as? AppSource.Saved ?: return@collect
                if (apks.none { it.id == saved.id }) sourceState.value = AppSource.Download(saved.versionName)
            }
        }
    }

    fun choose(source: AppSource) {
        sourceState.value = source
    }
}
