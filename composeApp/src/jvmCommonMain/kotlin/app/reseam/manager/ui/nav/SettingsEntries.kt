package app.reseam.manager.ui.nav

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.reseam.manager.AppGraph
import app.reseam.manager.ui.settings.LicensesScreen
import app.reseam.manager.ui.settings.LicensesViewModel
import app.reseam.manager.ui.settings.PatchScreen
import app.reseam.manager.ui.settings.PatchViewModel
import app.reseam.manager.ui.settings.SavedApksScreen
import app.reseam.manager.ui.settings.SavedApksViewModel
import app.reseam.manager.ui.settings.SettingsScreen
import app.reseam.manager.ui.settings.SettingsViewModel
import app.reseam.manager.ui.settings.SigningKeyScreen
import app.reseam.manager.ui.settings.SigningKeyViewModel
import app.reseam.manager.ui.settings.SourceReviewScreen
import app.reseam.manager.ui.settings.SourceReviewViewModel
import app.reseam.manager.ui.settings.SourceScreen
import app.reseam.manager.ui.settings.SourceViewModel
import app.reseam.manager.ui.settings.SourcesScreen
import app.reseam.manager.ui.settings.SourcesViewModel

fun EntryProviderScope<NavKey>.settingsEntries(graph: AppGraph, nav: Navigator) {
    entry<Route.Settings>(metadata = { paneRoles(it, list = true) }) {
        SettingsScreen(viewModel { SettingsViewModel(graph) }, onBack = nav::pop, onOpen = { nav.open(Route.Settings, it) })
    }
    entry<Route.Sources>(metadata = { paneRoles(it, list = true, detail = true) }) {
        SourcesScreen(viewModel { SourcesViewModel(graph) }, onBack = nav::pop, onOpen = { nav.open(Route.Sources, it) })
    }
    entry<Route.Source>(metadata = { paneRoles(it, list = true, detail = true) }) { route ->
        SourceScreen(viewModel { SourceViewModel(graph, route.id) }, onBack = nav::pop, onOpen = { nav.open(route, it) })
    }
    entry<Route.SourceReview>(metadata = { paneRoles(it, detail = true) }) {
        SourceReviewScreen(
            viewModel = viewModel { SourceReviewViewModel(graph) },
            onBack = nav::leaveReview,
            onOpen = {
                nav.closeReview()
                nav.replace(it)
            },
        )
    }
    entry<Route.Patch>(metadata = { paneRoles(it, detail = true) }) { route ->
        PatchScreen(viewModel { PatchViewModel(graph, route.bundleId, route.patchId) }, onBack = nav::pop)
    }
    entry<Route.SigningKey>(metadata = { paneRoles(it, detail = true) }) {
        SigningKeyScreen(viewModel { SigningKeyViewModel(graph) }, onBack = nav::pop)
    }
    entry<Route.SavedApks>(metadata = { paneRoles(it, detail = true) }) {
        SavedApksScreen(viewModel { SavedApksViewModel(graph) }, onBack = nav::pop)
    }
    entry<Route.Licenses>(metadata = { paneRoles(it, detail = true) }) {
        LicensesScreen(viewModel { LicensesViewModel() }, onBack = nav::pop)
    }
}
