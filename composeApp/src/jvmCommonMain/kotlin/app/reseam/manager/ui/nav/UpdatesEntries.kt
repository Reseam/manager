package app.reseam.manager.ui.nav

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.reseam.manager.AppGraph
import app.reseam.manager.resources.*
import app.reseam.manager.ui.announcements.AnnouncementScreen
import app.reseam.manager.ui.announcements.AnnouncementViewModel
import app.reseam.manager.ui.announcements.UpdatesScreen
import app.reseam.manager.ui.announcements.UpdatesViewModel
import app.reseam.manager.ui.settings.ReleaseScreen
import app.reseam.manager.ui.settings.ReleasesScreen
import app.reseam.manager.ui.settings.WhatsNewScreen
import app.reseam.manager.ui.settings.WhatsNewViewModel
import app.reseam.manager.ui.settings.bundleReleases
import app.reseam.manager.ui.settings.release
import org.jetbrains.compose.resources.stringResource

fun EntryProviderScope<NavKey>.updatesEntries(graph: AppGraph, nav: Navigator) {
    entry<Route.Updates>(metadata = { paneRoles(it, list = true, detail = true) }) {
        UpdatesScreen(viewModel { UpdatesViewModel(graph) }, onBack = nav::pop, onOpen = { nav.open(Route.Updates, it) })
    }
    entry<Route.Announcement>(metadata = { paneRoles(it, detail = true) }) { route ->
        AnnouncementScreen(viewModel { AnnouncementViewModel(graph, route.id) }, onBack = nav::pop)
    }
    entry<Route.WhatsNew>(metadata = { paneRoles(it, detail = true) }) { route ->
        WhatsNewScreen(viewModel { WhatsNewViewModel(graph, route.bundleId) }, onBack = nav::pop)
    }
    entry<Route.Releases>(metadata = { paneRoles(it, detail = true) }) { route ->
        ReleasesScreen(viewModel { bundleReleases(graph, route.bundleId) }, onBack = nav::pop)
    }
    entry<Route.Release>(metadata = { paneRoles(it, detail = true) }) { route ->
        val product = stringResource(if (route.bundleId == null) Res.string.app_name else Res.string.updates_patches)
        ReleaseScreen(viewModel { release(graph, route.bundleId, route.version) }, title = product, onBack = nav::pop)
    }
}
