package app.reseam.manager.ui.nav

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import app.reseam.manager.AppGraph

class Navigator(private val backStack: NavBackStack<NavKey>, private val graph: AppGraph) {
    val top: NavKey? get() = backStack.lastOrNull()

    /** Opens [route] from [from], dropping whatever [from] had opened. */
    fun open(from: Route, route: Route) {
        val index = backStack.lastIndexOf(from)
        while (backStack.size > index + 1) backStack.removeAt(backStack.lastIndex)
        backStack.add(route)
    }

    fun pop() {
        if (top == Route.SourceReview) closeReview()
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    fun home() {
        backStack.retainAll { it == Route.Home }
    }

    fun replace(route: Route) {
        backStack[backStack.lastIndex] = route
    }

    /** Shows [route] over whatever is open, going back to it when it's already in the stack. */
    fun show(route: Route) {
        val index = backStack.indexOf(route)
        if (index < 0) backStack.add(route) else while (backStack.size > index + 1) backStack.removeAt(backStack.lastIndex)
    }

    /** Ends the import on the review page as the page goes, so the sheet never shows it on the way out. */
    fun closeReview() {
        graph.sourceImports.current.value?.let { graph.sourceImports.dismiss(it.session) }
    }

    /** Takes the review page off the stack by name: after an add it's already been replaced. */
    fun leaveReview() {
        closeReview()
        backStack.remove(Route.SourceReview)
    }
}
