package app.reseam.manager.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.reseam.manager.data.TurnstileWidget
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed interface TurnstileEvent {
    data class Token(val token: String) : TurnstileEvent

    data object Expired : TurnstileEvent

    data object Failed : TurnstileEvent

    /** Whether the widget wants the person to act, which is the only time it shows. */
    data class Interactive(val shown: Boolean) : TurnstileEvent
}

/** Cloudflare's Turnstile widget on a page at [origin], the only site [widget]'s key answers for. */
@Composable
expect fun Turnstile(origin: String, widget: TurnstileWidget, dark: Boolean, onEvent: (TurnstileEvent) -> Unit, modifier: Modifier = Modifier)

/** What the page calls with each event, as `reseamTurnstile(name, value)`. */
internal const val TurnstileBridge = "reseamTurnstile"

internal fun turnstileEvent(name: String, value: String): TurnstileEvent? = when (name) {
    "token" -> TurnstileEvent.Token(value)
    "expired" -> TurnstileEvent.Expired
    "failed" -> TurnstileEvent.Failed
    "interactive" -> TurnstileEvent.Interactive(value.toBoolean())
    else -> null
}

/** [bridge] defines `reseamTurnstile` where the platform can't put a function on the page itself. */
internal fun turnstilePage(widget: TurnstileWidget, dark: Boolean, bridge: String = ""): String {
    val options = buildJsonObject {
        put("sitekey", widget.siteKey)
        put("action", widget.action)
        put("cData", widget.cData)
        put("theme", if (dark) "dark" else "light")
        put("size", "flexible")
        put("appearance", "interaction-only")
    }
    return """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;background:transparent}</style></head><body><div id="widget"></div><script>
        $bridge
        function render() {
          turnstile.render('#widget', Object.assign($options, {
            callback: token => $TurnstileBridge('token', token),
            'expired-callback': () => $TurnstileBridge('expired', ''),
            'error-callback': () => { $TurnstileBridge('failed', ''); return true; },
            'before-interactive-callback': () => $TurnstileBridge('interactive', 'true'),
            'after-interactive-callback': () => $TurnstileBridge('interactive', 'false'),
          }));
        }
        </script><script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit" onload="render()" onerror="$TurnstileBridge('failed', '')"></script></body></html>
    """.trimIndent()
}
