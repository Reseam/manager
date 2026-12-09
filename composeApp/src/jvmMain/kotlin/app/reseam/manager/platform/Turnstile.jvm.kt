package app.reseam.manager.platform

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import app.reseam.manager.data.TurnstileWidget
import app.reseam.manager.resources.*
import ca.weblite.webview.JavascriptFunction
import ca.weblite.webview.swing.WebViewComponent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.stringResource

private const val PageLoaded = "reseamPageLoaded"

/** A small page the site serves, replaced with the widget's own so it runs at the site's origin. */
private const val StandInPath = "/robots.txt"

@Composable
actual fun Turnstile(origin: String, widget: TurnstileWidget, dark: Boolean, onEvent: (TurnstileEvent) -> Unit, modifier: Modifier) {
    val events by rememberUpdatedState(onEvent)
    val webView = remember { runCatching { WebViewComponent.create() }.getOrNull() }
    if (webView == null) {
        Text(stringResource(Res.string.check_unavailable), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        return
    }
    DisposableEffect(webView) { onDispose(webView::dispose) }
    SwingPanel(factory = { webView }, modifier = modifier)
    LaunchedEffect(webView) {
        val loaded = CompletableDeferred<Unit>()
        val received = Channel<TurnstileEvent>(Channel.UNLIMITED)
        webView.addJavascriptFunction(PageLoaded, JavascriptFunction { loaded.complete(Unit); "null" })
        webView.addJavascriptFunction(
            TurnstileBridge,
            JavascriptFunction { arguments ->
                val (name, value) = Json.decodeFromString<List<String>>(arguments)
                turnstileEvent(name, value)?.let(received::trySend)
                "null"
            },
        )
        webView.addOnBeforeLoad("addEventListener('DOMContentLoaded', () => $PageLoaded())")
        webView.setUrl(origin + StandInPath)
        loaded.await()
        webView.eval("document.open(); document.write(${Json.encodeToString(turnstilePage(widget, dark))}); document.close();")
        for (event in received) events(event)
    }
}
