package app.reseam.manager.ui.app

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Chevron
import app.reseam.manager.ui.components.GroupedItem
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.ItemGroup
import app.reseam.manager.ui.components.PatchesCard
import app.reseam.manager.ui.components.SectionLabel
import app.reseam.manager.ui.components.SwitchItem
import app.reseam.manager.ui.theme.Space
import org.jetbrains.compose.resources.stringResource

private const val PreviewChips = 4

@Composable
internal fun ColumnScope.SetupSection(session: PatchSession, canMount: Boolean, onSelectPatches: () -> Unit, onChooseSource: () -> Unit) {
    val editor by session.editor.collectAsStateWithLifecycle()
    val source by session.source.collectAsStateWithLifecycle()
    val versions by session.versions.collectAsStateWithLifecycle()
    val listings by session.listings.collectAsStateWithLifecycle()
    val mount by session.mount.collectAsStateWithLifecycle()
    var choosingPresets by remember { mutableStateOf(false) }
    SectionLabel(stringResource(Res.string.app_patches))
    editor?.let { editor ->
        val enabled = editor.listed.filter(editor::on)
        PatchesCard(
            title = patchCounts(editor),
            chips = enabled.take(PreviewChips).map { it.text.name },
            more = (enabled.size - PreviewChips).takeIf { it > 0 }?.let { stringResource(Res.string.app_more, it) },
            onClick = onSelectPatches,
            note = editorNote(editor),
        )
        ItemGroup {
            item { shape ->
                GroupedItem(
                    title = stringResource(Res.string.app_presets),
                    supporting = presetsLabel(editor),
                    shape = shape,
                    icon = Icons.Sliders,
                    onClick = { choosingPresets = true },
                    trailing = { Chevron() },
                )
            }
        }
    }
    SectionLabel(stringResource(Res.string.app_file), Modifier.padding(top = Space.sm))
    ItemGroup {
        source?.let { current ->
            item { shape ->
                GroupedItem(
                    title = current.title(),
                    supporting = current.supporting(versions, listings),
                    shape = shape,
                    icon = current.icon,
                    onClick = onChooseSource,
                    trailing = { Chevron() },
                )
            }
        }
        if (canMount) {
            item { shape ->
                SwitchItem(stringResource(Res.string.app_mount), mount, session::setMount, shape, supporting = stringResource(Res.string.app_mount_supporting), icon = Icons.Layers)
            }
        }
    }
    if (choosingPresets) PresetsSheet(session, onDismiss = { choosingPresets = false })
}
