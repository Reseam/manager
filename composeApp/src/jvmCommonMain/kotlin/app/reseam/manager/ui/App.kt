package app.reseam.manager.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.reseam.manager.AppGraph
import app.reseam.manager.Notices
import app.reseam.manager.data.HoldChecks
import app.reseam.manager.platform.layoutDirection
import app.reseam.manager.platform.rememberAppLocale
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.IconButton
import app.reseam.manager.ui.components.IconButtonStyle
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.nav.AppNavigation
import app.reseam.manager.ui.theme.Layout
import app.reseam.manager.ui.theme.Motion
import app.reseam.manager.ui.theme.Radius
import app.reseam.manager.ui.theme.ReseamColors
import app.reseam.manager.ui.theme.ReseamTheme
import app.reseam.manager.ui.theme.Sizes
import app.reseam.manager.ui.theme.Space
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

private const val NoticeMillis = 6_000L

val LocalNotices = staticCompositionLocalOf<Notices> { error("Notices are provided by ReseamApp") }

@Composable
fun ReseamApp(graph: AppGraph, colors: ReseamColors) {
    val focusManager = LocalFocusManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(graph, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { graph.updateChecks.onForeground() }
    }
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val locale = rememberAppLocale(settings.language)
    // The app's language can differ from the device's, and the desktop window never follows one.
    CompositionLocalProvider(LocalNotices provides graph.notices, LocalLayoutDirection provides locale.layoutDirection) {
        ReseamTheme(colors) {
            var focusedBounds by remember { mutableStateOf<Rect?>(null) }
            // The initial pass sees every press before buttons and lists consume it. Focus clears on release: the back
            // gesture starts as a press too, then Android cancels it, and Back has to find the field still focused.
            val dismissFocus = Modifier.onFocusedBoundsChanged { focusedBounds = it?.boundsInRoot() }.pointerInput(focusManager) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (focusedBounds?.contains(down.position) != false) return@awaitEachGesture
                    var event = awaitPointerEvent(PointerEventPass.Initial)
                    while (event.changes.fastAny { it.pressed }) event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.fastAny { it.changedToUp() }) focusManager.clearFocus()
                }
            }
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).then(dismissFocus)) {
                AppNavigation(graph, locale)
                NoticeHost(graph.notices, Modifier.align(Alignment.BottomCenter))
                HoldCheckHost(graph.holdChecks)
            }
        }
    }
}

/** A source's check shows over whatever asked for the download. */
@Composable
private fun HoldCheckHost(checks: HoldChecks) {
    val pending by checks.pending.collectAsStateWithLifecycle()
    pending?.let { current -> key(current) { HoldCheckSheet(current.check, onPassed = current::pass, onDismiss = current::dismiss) } }
}

@Composable
private fun NoticeHost(notices: Notices, modifier: Modifier) {
    val posted by notices.posted.collectAsStateWithLifecycle()
    LaunchedEffect(posted) {
        val current = posted ?: return@LaunchedEffect
        delay(NoticeMillis)
        notices.dismiss(current)
    }
    AnimatedVisibility(
        visible = posted != null,
        modifier = modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(start = Layout.margin, end = Layout.margin, bottom = Sizes.searchBar + Space.xxxl),
        enter = fadeIn(tween(Motion.short4)) + slideInVertically(tween(Motion.medium2, easing = Motion.emphasizedDecelerate)) { it / 2 },
        exit = fadeOut(tween(Motion.short4)) + slideOutVertically(tween(Motion.short4, easing = Motion.emphasizedAccelerate)) { it / 2 },
    ) {
        val current = posted ?: return@AnimatedVisibility
        Surface(Modifier.widthIn(max = 560.dp), shape = RoundedCornerShape(Radius.xs), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
            Row(Modifier.padding(start = Space.lg, end = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                Text(current.notice.text(), Modifier.weight(1f, fill = false).padding(vertical = Space.md + Space.xxs), style = MaterialTheme.typography.bodyMedium)
                IconButton(Icons.Close, stringResource(Res.string.dismiss), { notices.dismiss(current) }, style = IconButtonStyle.Inverse)
            }
        }
    }
}
