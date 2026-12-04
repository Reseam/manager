package app.reseam.manager.ui.nav

import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.reseam.manager.AppGraph
import app.reseam.manager.ui.app.AppPageScreen
import app.reseam.manager.ui.app.AppPageViewModel
import app.reseam.manager.ui.app.PatchSessions
import app.reseam.manager.ui.app.PatchesScreen
import app.reseam.manager.ui.crashes.CrashScreen
import app.reseam.manager.ui.crashes.CrashViewModel
import app.reseam.manager.ui.crashes.CrashesScreen
import app.reseam.manager.ui.crashes.CrashesViewModel
import app.reseam.manager.ui.home.HomeScreen
import app.reseam.manager.ui.home.HomeViewModel
import app.reseam.manager.ui.run.RunScreen
import app.reseam.manager.ui.run.RunViewModel
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class)
fun EntryProviderScope<NavKey>.appEntries(graph: AppGraph, sessions: PatchSessions, nav: Navigator) {
    entry<Route.Home>(metadata = { paneRoles(it, list = true) }) {
        HomeScreen(
            viewModel = viewModel { HomeViewModel(graph) },
            onOpen = { nav.open(Route.Home, it) },
            onSettings = { nav.open(Route.Home, Route.Settings) },
            onUpdates = { nav.open(Route.Home, Route.Updates) },
        )
    }
    entry<Route.App>(metadata = { paneRoles(it, list = true, detail = true) + ContainerTransition }) { route ->
        val session = sessions.get(route.packageName, route.picked)
        AppPageScreen(
            viewModel = viewModel { AppPageViewModel(graph, session) },
            onBack = nav::pop,
            onSelectPatches = { nav.open(route, Route.Patches(route.packageName)) },
            onRun = { nav.open(route, it) },
            onCrashes = { nav.open(route, Route.Crashes(it)) },
        )
    }
    entry<Route.Patches>(metadata = { paneRoles(it, detail = true) }) { route ->
        PatchesScreen(sessions.get(route.packageName), onDone = nav::pop, onReview = { nav.show(Route.SourceReview) })
    }
    entry<Route.Run> { route ->
        RunScreen(
            viewModel = viewModel { RunViewModel(graph, route, createSavedStateHandle()) },
            onClose = nav::pop,
            onFinished = nav::home,
            onInstallInstead = { nav.replace(route.copy(mount = false, startedAtEpochMs = Clock.System.now().toEpochMilliseconds())) },
        )
    }
    entry<Route.Crashes>(metadata = { paneRoles(it, detail = true) }) { route ->
        CrashesScreen(viewModel { CrashesViewModel(graph, route.build) }, onBack = nav::pop, onOpen = { nav.open(route, it) })
    }
    entry<Route.Crash>(metadata = { paneRoles(it, detail = true) }) { route ->
        CrashScreen(viewModel { CrashViewModel(graph, route.id) }, onBack = nav::pop)
    }
}
