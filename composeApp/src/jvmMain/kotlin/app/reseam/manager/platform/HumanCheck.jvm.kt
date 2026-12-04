package app.reseam.manager.platform

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import app.reseam.manager.resources.*
import ca.weblite.webview.JavascriptFunction
import ca.weblite.webview.swing.WebViewComponent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.future.await
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.stringResource

private const val ClearanceCookie = "cf_clearance="
private const val PageLoaded = "reseamPageLoaded"

@Composable
actual fun HumanCheck(url: String, onVerified: () -> Unit, onNotChallenged: () -> Unit) {
    val verified by rememberUpdatedState(onVerified)
    val webView = remember { runCatching { WebViewComponent.create() }.getOrNull() }
    if (webView == null) {
        Text(stringResource(Res.string.check_unavailable), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        return
    }
    DisposableEffect(webView) { onDispose(webView::dispose) }
    SwingPanel(factory = { webView }, modifier = Modifier.fillMaxWidth().height(420.dp))
    LaunchedEffect(webView) {
        val stale = DesktopSourceSession.cookies(url)?.clearance()
        // Passing sets a fresh clearance cookie and reloads, and a loaded page means the engine is attached.
        val loads = Channel<Unit>(Channel.CONFLATED)
        webView.addJavascriptFunction(PageLoaded, JavascriptFunction { loads.trySend(Unit); "null" })
        webView.addOnBeforeLoad("addEventListener('DOMContentLoaded', () => $PageLoaded())")
        webView.setUrl(url)
        val cookies = loads.receiveAsFlow()
            .map { webView.getCookies(url).await().orEmpty() }
            .first { it.clearance().let { clearance -> clearance != null && clearance != stale } }
        DesktopSourceSession.verified(url, Json.decodeFromString(webView.evalAsync("return navigator.userAgent").await()), cookies)
        verified()
    }
}

private fun String.clearance() = split("; ").firstOrNull { it.startsWith(ClearanceCookie) }
