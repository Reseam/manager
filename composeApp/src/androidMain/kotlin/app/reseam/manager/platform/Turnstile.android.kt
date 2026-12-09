package app.reseam.manager.platform

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.reseam.manager.data.TurnstileWidget

private const val BridgeObject = "ReseamTurnstile"

@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun Turnstile(origin: String, widget: TurnstileWidget, dark: Boolean, onEvent: (TurnstileEvent) -> Unit, modifier: Modifier) {
    val events by rememberUpdatedState(onEvent)
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                setBackgroundColor(Color.TRANSPARENT)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                // Calls arrive on a background thread.
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun send(name: String, value: String) {
                            turnstileEvent(name, value)?.let { event -> post { events(event) } }
                        }
                    },
                    BridgeObject,
                )
                val bridge = "const $TurnstileBridge = (name, value) => $BridgeObject.send(name, value);"
                loadDataWithBaseURL("$origin/", turnstilePage(widget, dark, bridge), "text/html", "utf-8", null)
            }
        },
        onRelease = WebView::destroy,
    )
}
