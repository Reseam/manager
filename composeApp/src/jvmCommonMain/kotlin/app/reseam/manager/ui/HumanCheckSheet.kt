package app.reseam.manager.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.reseam.manager.platform.HumanCheck
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Button
import app.reseam.manager.ui.components.ButtonStyle
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.Sheet
import org.jetbrains.compose.resources.stringResource

/**
 * The download site's check that a person is there; what waited on it continues once [onVerified]. When the site lets the
 * browser in without a check, the user retries: retrying by itself could go back and forth for as long as the site keeps
 * stopping Manager but not the browser.
 */
@Composable
fun HumanCheckSheet(url: String, onVerified: () -> Unit, onDismiss: () -> Unit) {
    var notChallenged by remember { mutableStateOf(false) }
    Sheet(stringResource(Res.string.check_title), onDismiss = onDismiss) {
        val body = if (notChallenged) Res.string.check_not_challenged else Res.string.check_body
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (notChallenged) {
            Button(stringResource(Res.string.try_again), onVerified, style = ButtonStyle.Tonal, icon = Icons.Retry)
        } else {
            HumanCheck(url, onVerified = onVerified, onNotChallenged = { notChallenged = true })
        }
    }
}
