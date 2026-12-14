package app.reseam.manager.ui

import androidx.compose.runtime.Composable
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Dialog
import app.reseam.manager.ui.components.DialogAction
import app.reseam.manager.ui.components.Icons
import org.jetbrains.compose.resources.stringResource

@Composable
fun LinkDialog(ask: LinkAsk, onAccept: () -> Unit, onDismiss: () -> Unit) {
    val heldBy = ask.heldByName
    val (body, confirm) = when {
        ask.asRoot && heldBy != null -> stringResource(Res.string.links_body_root_held, ask.domain, heldBy, ask.appName) to stringResource(Res.string.links_open_in, ask.appName)
        ask.asRoot -> stringResource(Res.string.links_body_root, ask.domain, ask.appName) to stringResource(Res.string.links_open_in, ask.appName)
        heldBy != null -> stringResource(Res.string.links_body_held, ask.domain, heldBy) to stringResource(Res.string.links_open_settings_of, heldBy)
        else -> stringResource(Res.string.links_body, ask.domain, ask.appName) to stringResource(Res.string.links_open_settings)
    }
    Dialog(
        headline = stringResource(Res.string.links_title, ask.appName),
        body = body,
        icon = Icons.Globe,
        onDismiss = onDismiss,
        actions = listOf(DialogAction(stringResource(Res.string.links_not_now), onDismiss), DialogAction(confirm, onAccept)),
    )
}
