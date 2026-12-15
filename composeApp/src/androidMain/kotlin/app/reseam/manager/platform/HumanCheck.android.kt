package app.reseam.manager.platform

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.reseam.manager.ui.theme.Radius

private const val ClearanceCookie = "cf_clearance="

// The header the site's challenge pages come with, which the downloader reads too.
private const val MitigatedHeader = "cf-mitigated"

private const val CheckHeightFraction = 0.6f
private val MinCheckHeight = 420.dp

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
actual fun HumanCheck(url: String, onVerified: () -> Unit, onNotChallenged: () -> Unit) {
    val verified by rememberUpdatedState(onVerified)
    val notChallenged by rememberUpdatedState(onNotChallenged)
    AndroidView(
        modifier = Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp.dp * CheckHeightFraction).coerceAtLeast(MinCheckHeight)).clip(RoundedCornerShape(Radius.md)),
        factory = { context ->
            val cookies = CookieManager.getInstance()
            fun clearance() = cookies.getCookie(url)?.split("; ")?.firstOrNull { it.startsWith(ClearanceCookie) }
            val stale = clearance()
            fun cleared() = clearance().let { it != null && it != stale }
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                cookies.setAcceptThirdPartyCookies(this, true)
                // The sheet would take the drag for its own, and the page's checkbox can be below the fold with a large font.
                setOnTouchListener { view, _ ->
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    false
                }
                webViewClient = object : WebViewClient() {
                    private var finished = false

                    // Set by the site's answer to the page the browser last asked for. Requests come on a background thread.
                    @Volatile private var challenged = false

                    private fun finish(view: WebView, outcome: () -> Unit) {
                        if (finished) return
                        finished = true
                        view.stopLoading()
                        cookies.flush()
                        outcome()
                    }

                    // Passing sets a fresh clearance cookie and reloads; stop there so only the check is ever shown.
                    override fun onPageStarted(view: WebView, started: String, favicon: Bitmap?) {
                        if (cleared()) finish(view, verified)
                    }

                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        if (request.isForMainFrame) challenged = false
                        return null
                    }

                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                        val headers = response.responseHeaders.orEmpty()
                        if (request.isForMainFrame && headers.any { (name, value) -> name.equals(MitigatedHeader, ignoreCase = true) && value == "challenge" }) challenged = true
                    }

                    // A page that loads without the check means the site let the browser in, which leaves nothing to pass.
                    override fun onPageFinished(view: WebView, loaded: String) {
                        if (!challenged) finish(view, if (cleared()) verified else notChallenged)
                    }
                }
                loadUrl(url)
            }
        },
        onRelease = WebView::destroy,
    )
}
