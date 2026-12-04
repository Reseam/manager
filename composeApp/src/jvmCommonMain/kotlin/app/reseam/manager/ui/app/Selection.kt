package app.reseam.manager.ui.app

import androidx.compose.runtime.Composable
import app.reseam.manager.PatchEditor
import app.reseam.manager.PatchRow
import app.reseam.manager.resources.*
import app.reseam.manager.sdk.option
import app.reseam.manager.ui.components.NoteTone
import app.reseam.manager.ui.components.RowNote
import app.reseam.manager.ui.describe
import app.reseam.sdk.PatchPreset
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun patchCounts(editor: PatchEditor): String = when {
    editor.allSourcesOff -> stringResource(Res.string.patches_sources_unused)
    editor.failure != null -> stringResource(Res.string.patches_uncombinable)
    else -> editor.counts
        .map { pluralStringResource(if (it.universal) Res.plurals.patch_count_universal else Res.plurals.patch_count, it.total, it.selected, it.total) }
        .reduceOrNull { first, second -> stringResource(Res.string.joined, first, second) }
        .orEmpty()
}

@Composable
fun presetLabel(preset: PatchPreset?): String = stringResource(
    when (preset) {
        PatchPreset.RECOMMENDED -> Res.string.preset_recommended
        PatchPreset.ALL -> Res.string.preset_all
        PatchPreset.NONE -> Res.string.preset_none
        null -> Res.string.preset_custom
    },
)

/** Why the patches can't run as chosen: the SDK can't plan the choice, or a chosen patch lacks options. */
@Composable
fun editorNote(editor: PatchEditor): RowNote? =
    editor.failure?.let { RowNote(stringResource(Res.string.patches_uncombinable_note, it.describe()), NoteTone.Error) }
        ?: editor.incomplete.firstOrNull()?.let { neededOptionsNote(it) }

@Composable
private fun neededOptionsNote(row: PatchRow): RowNote =
    RowNote(stringResource(Res.string.patch_options_missing, row.text.name, row.neededOptions.joinToString { row.text.option(it.key).title }), NoteTone.Error)

@Composable
fun rowNotes(row: PatchRow, editor: PatchEditor, versionName: String?): List<RowNote> = listOfNotNull(
    untestedNote(row, editor, versionName),
    requiredNote(editor.requiredBy(row)),
    if (row.enabled && row.neededOptions.isNotEmpty()) neededOptionsNote(row) else null,
) + editor.missingSources(row).map { name -> missingSourceNote(name, editor) }

@Composable
private fun missingSourceNote(name: String, editor: PatchEditor): RowNote = RowNote(
    stringResource(if (editor.unusedSource(name) != null) Res.string.patches_needs_unused_source else Res.string.patches_needs_source, name),
    NoteTone.Error,
)

@Composable
private fun untestedNote(row: PatchRow, editor: PatchEditor, versionName: String?): RowNote? = when {
    row.compatible -> null
    editor.versionTested && versionName != null -> RowNote(stringResource(Res.string.patches_other_version, versionName), NoteTone.Error)
    editor.allowIncompatible -> RowNote(versionName?.let { stringResource(Res.string.patches_untested_allowed, it) } ?: stringResource(Res.string.patches_untested_newest_allowed), NoteTone.Caution)
    else -> RowNote(versionName?.let { stringResource(Res.string.patches_untested, it) } ?: stringResource(Res.string.patches_untested_newest), NoteTone.Error)
}

@Composable
private fun requiredNote(dependents: List<PatchRow>): RowNote? {
    val first = dependents.firstOrNull()?.meta?.spec?.name ?: return null
    val text = if (dependents.size == 1) {
        stringResource(Res.string.patches_required_by, first)
    } else {
        pluralStringResource(Res.plurals.patches_required_by_more, dependents.size - 1, dependents.size - 1, first)
    }
    return RowNote(text, NoteTone.Info)
}
