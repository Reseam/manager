package app.reseam.manager.ui.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.reseam.manager.PatchEditor
import app.reseam.manager.PatchRow
import app.reseam.manager.data.CommunityBundle
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Dialog
import app.reseam.manager.ui.components.DialogAction
import app.reseam.manager.ui.components.DownloadProgress
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.Spinner
import app.reseam.manager.ui.fingerprint
import app.reseam.manager.ui.theme.Sizes
import app.reseam.manager.ui.theme.Space
import app.reseam.manager.ui.theme.extendedTypography
import org.jetbrains.compose.resources.stringResource

/**
 * Before a run, the sources the chosen patches need that the app's builds don't load: [onAdd] adds the community ones and
 * turns on the left-out ones, then patches; [onWithout] patches without them.
 */
@Composable
fun NeededSourcesDialog(
    editor: PatchEditor,
    addable: Map<String, CommunityBundle>,
    adding: AddingSources?,
    onAdd: () -> Unit,
    onWithout: () -> Unit,
    onDismiss: () -> Unit,
) {
    val needed = editor.neededSources
    val usable = needed.keys.filter { editor.unusedSource(it) != null || it in addable }
    Dialog(
        headline = stringResource(Res.string.sources_needed_title),
        icon = Icons.Layers,
        onDismiss = { if (adding == null) onDismiss() },
        actions = listOfNotNull(
            DialogAction(stringResource(Res.string.sources_needed_without), onWithout, enabled = adding == null && editor.enabled.isNotEmpty()),
            DialogAction(
                stringResource(if (usable.any { it in addable }) Res.string.sources_needed_add else Res.string.sources_needed_use),
                onAdd,
                enabled = adding == null,
            ).takeIf { usable.isNotEmpty() },
        ),
    ) {
        needed.forEach { (name, rows) -> NeededSource(name, rows, addable[name], editor.unusedSource(name) != null) }
        val transfer = adding?.transfer
        if (transfer != null) {
            DownloadProgress(transfer, Modifier.fillMaxWidth())
        } else if (adding != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                Spinner(Modifier.size(Sizes.iconSm), color = MaterialTheme.colorScheme.primary)
                Text(stringResource(Res.string.sources_needed_adding), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun NeededSource(name: String, rows: List<PatchRow>, listing: CommunityBundle?, off: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
        Text(name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        when {
            off -> Text(stringResource(Res.string.sources_needed_off), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            listing != null -> {
                Text(stringResource(Res.string.sources_by, listing.author), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Text(listing.publicKey.fingerprint(), style = MaterialTheme.extendedTypography.monoSmall, color = colors.onSurfaceVariant)
            }
            else -> Text(stringResource(Res.string.sources_needed_unlisted), style = MaterialTheme.typography.bodyMedium, color = colors.error)
        }
        Text(stringResource(Res.string.sources_needed_by, rows.joinToString { it.text.name }), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}
