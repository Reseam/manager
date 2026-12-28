package app.reseam.manager.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.reseam.manager.PatchEditor
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.GroupedItem
import app.reseam.manager.ui.components.ItemGroup
import app.reseam.manager.ui.components.SectionLabel
import app.reseam.manager.ui.components.SelectedMark
import app.reseam.manager.ui.components.Sheet
import app.reseam.sdk.PatchPreset
import org.jetbrains.compose.resources.stringResource

/** The patch preset of [editor], then the profile each source's settings start from when it isn't the default. */
@Composable
fun presetsLabel(editor: PatchEditor): String =
    editor.profileChoices.mapNotNull { choice -> choice.profiles.firstOrNull { it.key == choice.chosen }?.title }
        .fold(presetLabel(editor.preset)) { label, profile -> stringResource(Res.string.joined, label, profile) }

/** Picks which patches run and what their settings start from. Several sources each get their own. */
@Composable
fun PresetsSheet(session: PatchSession, onDismiss: () -> Unit) {
    val editor = session.editor.collectAsStateWithLifecycle().value ?: return
    val sources = editor.sources.filter { it.used }
    val only = sources.size == 1
    Sheet(stringResource(Res.string.app_presets), onDismiss) {
        sources.forEach { source ->
            val current = if (only) editor.preset else editor.preset(source.name)
            SectionLabel(groupLabel(stringResource(Res.string.app_patches), source.name.takeUnless { only }))
            ItemGroup {
                PatchPreset.entries.forEach { preset ->
                    item { shape -> PresetItem(presetLabel(preset), null, preset == current, shape) { if (only) session.apply(preset) else session.apply(preset, source.name) } }
                }
            }
            editor.profileChoices.firstOrNull { it.bundle == source.name }?.let { choice ->
                SectionLabel(groupLabel(stringResource(Res.string.presets_settings), source.name.takeUnless { only }))
                ItemGroup {
                    item { shape -> PresetItem(presetLabel(PatchPreset.RECOMMENDED), stringResource(Res.string.profile_default_supporting), choice.chosen == null, shape) { session.start(choice.bundle, null) } }
                    choice.profiles.forEach { profile ->
                        item { shape -> PresetItem(profile.title, profile.description, profile.key == choice.chosen, shape) { session.start(choice.bundle, profile.key) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun groupLabel(group: String, source: String?): String = if (source == null) group else stringResource(Res.string.joined, source, group)

@Composable
private fun PresetItem(title: String, supporting: String?, selected: Boolean, shape: Shape, onClick: () -> Unit) {
    GroupedItem(title = title, supporting = supporting, shape = shape, selected = selected, onClick = onClick, trailing = { if (selected) SelectedMark() })
}
