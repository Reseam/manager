package app.reseam.manager.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import app.reseam.manager.data.Gesture
import app.reseam.manager.data.HoldCheck
import app.reseam.manager.data.PassedCheck
import app.reseam.manager.platform.Turnstile
import app.reseam.manager.platform.TurnstileEvent
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Button
import app.reseam.manager.ui.components.ButtonStyle
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.Sheet
import org.jetbrains.compose.resources.stringResource

/** Turnstile's flexible widget is this tall when it asks for a tap. */
private val TurnstileHeight = 65.dp

/**
 * The download source's check: one press on the button while Turnstile runs out of sight, and the download goes on once
 * both are through. Turnstile only shows when it wants a tap of its own.
 */
@Composable
fun HoldCheckSheet(check: HoldCheck, onPassed: (PassedCheck) -> Unit, onDismiss: () -> Unit) {
    var token by remember { mutableStateOf<String?>(null) }
    var gesture by remember { mutableStateOf<Gesture?>(null) }
    var interactive by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val passed by rememberUpdatedState(onPassed)
    LaunchedEffect(token, gesture) {
        passed(PassedCheck(token ?: return@LaunchedEffect, gesture ?: return@LaunchedEffect))
    }
    Sheet(stringResource(Res.string.check_title), onDismiss, supporting = stringResource(Res.string.hold_body)) {
        HoldButton(check.hold, verifying = gesture != null && !failed, onHeld = { gesture = it })
        if (failed) {
            Text(stringResource(Res.string.hold_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            val retry = {
                failed = false
                attempt += 1
            }
            Button(stringResource(Res.string.try_again), retry, Modifier.fillMaxWidth(), style = ButtonStyle.Tonal, icon = Icons.Retry)
        } else {
            key(attempt) {
                Turnstile(
                    check.origin,
                    check.turnstile,
                    dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f,
                    onEvent = { event ->
                        when (event) {
                            is TurnstileEvent.Token -> token = event.token
                            TurnstileEvent.Expired -> token = null
                            TurnstileEvent.Failed -> {
                                token = null
                                interactive = false
                                failed = true
                            }
                            is TurnstileEvent.Interactive -> interactive = event.shown
                        }
                    },
                    // The widget keeps running while it's out of sight, which a view with no height might not.
                    modifier = Modifier.fillMaxWidth().height(if (interactive) TurnstileHeight else 1.dp),
                )
            }
        }
    }
}
