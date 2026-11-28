package app.reseam.manager.ui.nav

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.reseam.manager.AppGraph
import app.reseam.manager.ui.app.PatchSessions
import app.reseam.manager.ui.home.HomePlaceholder
import app.reseam.manager.ui.settings.AddSourceSheet
import app.reseam.manager.ui.settings.AddSourceViewModel
import app.reseam.manager.ui.settings.SourcesScreen
import app.reseam.manager.ui.settings.SourcesViewModel
import java.util.Locale

private val SlideDistance = 30.dp

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppNavigation(graph: AppGraph, locale: Locale) {
    val backStack = rememberNavBackStack(NavState, Route.Home)
    val nav = remember(backStack, graph) { Navigator(backStack, graph) }
    val sessions = remember(graph) { PatchSessions(graph) }
    LaunchedEffect(sessions) {
        snapshotFlow { backStack.mapNotNull { (it as Route).packageName }.toSet() }.collect(sessions::retain)
    }
    LaunchedEffect(graph) {
        graph.sourceImports.added.collect { id -> if (nav.top == Route.SourceReview) nav.replace(Route.Source(id)) else nav.show(Route.Source(id)) }
    }
    LaunchedEffect(graph) {
        graph.shownCrashes.collect { id -> nav.show(Route.Crash(id)) }
    }

    val toStart = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val slide = with(LocalDensity.current) { SlideDistance.roundToPx() } * toStart
    val forward = remember(slide) { sharedAxis(slide) }
    val backward = remember(slide) { sharedAxis(-slide) }
    val twoPane = remember {
        TwoPaneStrategy { list ->
            when (list) {
                Route.Settings -> SourcesScreen(viewModel { SourcesViewModel(graph) }, onBack = {}, onOpen = { nav.open(Route.Settings, it) })
                else -> HomePlaceholder()
            }
        }
    }

    // Text is read when a screen composes, so a new language composes the screens again. The back stack and sessions stay.
    key(locale) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= TwoPaneWidth
            SharedTransitionLayout {
                CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                    NavDisplay(
                        backStack = backStack,
                        onBack = nav::pop,
                        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator(), ExitingPageInputBlock),
                        sceneStrategies = if (wide) listOf(twoPane) else emptyList(),
                        transitionSpec = { forward },
                        popTransitionSpec = { backward },
                        predictivePopTransitionSpec = { backward },
                        entryProvider = entryProvider {
                            appEntries(graph, sessions, nav)
                            settingsEntries(graph, nav)
                            updatesEntries(graph, nav)
                        },
                    )
                }
            }
        }
        AddSourceSheet(
            viewModel { AddSourceViewModel(graph) },
            reviewing = nav.top == Route.SourceReview,
            onReview = { nav.show(Route.SourceReview) },
            onOpen = nav::show,
        )
    }
}
