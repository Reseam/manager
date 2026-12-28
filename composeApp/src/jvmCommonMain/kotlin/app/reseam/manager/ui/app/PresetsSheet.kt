package app.reseam.manager.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.reseam.manager.PatchEditor
import app.reseam.manager.ProfileChoice
import app.reseam.manager.resources.*
import app.reseam.manager.sdk.EverythingOn
import app.reseam.manager.ui.components.GroupedItem
import app.reseam.manager.ui.components.ItemGroup
import app.reseam.manager.ui.components.SectionLabel
import app.reseam.manager.ui.components.SelectedMark
import app.reseam.manager.ui.components.Sheet
import app.reseam.sdk.PatchPreset
import org.jetbrains.compose.resources.stringResource

/** The patch preset of [editor], then the profile each source's settings start from when it isn't the recommended one. */
@Composable
fun presetsLabel(editor: PatchEditor): String =
    editor.profileChoices.mapNotNull { it.chosenTitle() }.fold(presetLabel(editor.preset)) { label, profile -> stringResource(Res.string.joined, label, profile) }

@Composable
private fun ProfileChoice.chosenTitle(): String? =
    if (chosen == EverythingOn) stringResource(Res.string.profile_everything_on) else profiles.firstOrNull { it.key == chosen }?.title

/** Picks which patches run and what their settings start from. Several sources each get their own. */
@Composable
fun PresetsSheet(session: PatchSession, onDismiss: () -> Unit) {
    val editor = session.editor.collectAsStateWithLifecycle().value ?: return
    val only = editor.profileChoices.size == 1
    Sheet(stringResource(Res.string.app_presets), onDismiss) {
        editor.profileChoices.forEach { choice ->
            val source = choice.bundle.takeUnless { only }
            val current = if (only) editor.preset else editor.preset(choice.bundle)
            SectionLabel(groupLabel(stringResource(Res.string.app_patches), source))
            ItemGroup {
                PatchPreset.entries.forEach { preset ->
                    item { shape -> PresetItem(presetLabel(preset), null, preset == current, shape) { if (only) session.apply(preset) else session.apply(preset, choice.bundle) } }
                }
            }
            SectionLabel(groupLabel(stringResource(Res.string.presets_settings), source))
            ItemGroup {
                item { shape -> PresetItem(presetLabel(PatchPreset.RECOMMENDED), stringResource(Res.string.profile_default_supporting), choice.chosen == null, shape) { session.start(choice.bundle, null) } }
                item { shape ->
                    PresetItem(stringResource(Res.string.profile_everything_on), stringResource(Res.string.profile_everything_on_supporting), choice.chosen == EverythingOn, shape) {
                        session.start(choice.bundle, EverythingOn)
                    }
                }
                choice.profiles.forEach { profile ->
                    item { shape -> PresetItem(profile.title, profile.description, profile.key == choice.chosen, shape) { session.start(choice.bundle, profile.key) } }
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
