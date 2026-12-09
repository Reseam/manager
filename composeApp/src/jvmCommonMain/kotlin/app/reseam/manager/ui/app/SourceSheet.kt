package app.reseam.manager.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.Fit
import app.reseam.manager.resources.*
import app.reseam.manager.ui.byteSize
import app.reseam.manager.ui.components.CheckboxItem
import app.reseam.manager.ui.components.GroupedItem
import app.reseam.manager.ui.components.ItemGroup
import app.reseam.manager.ui.components.SectionLabel
import app.reseam.manager.ui.components.SelectedMark
import app.reseam.manager.ui.components.Sheet
import app.reseam.manager.ui.versionLabel
import org.jetbrains.compose.resources.stringResource

@Composable
fun SourceSheet(viewModel: AppPageViewModel, onDismiss: () -> Unit) {
    val session = viewModel.session
    val current by session.source.collectAsStateWithLifecycle()
    val versions by session.versions.collectAsStateWithLifecycle()
    val listings by session.listings.collectAsStateWithLifecycle()
    val fit by session.fit.collectAsStateWithLifecycle()
    val mount by session.mount.collectAsStateWithLifecycle()
    val saved by viewModel.savedApks.collectAsStateWithLifecycle()
    val presence by viewModel.presence.collectAsStateWithLifecycle()
    val choose = { source: AppSource ->
        session.choose(source)
        onDismiss()
    }
    Sheet(stringResource(Res.string.app_file), onDismiss) {
        DownloadSection(current, versions, listings, choose)
        if (saved.isNotEmpty()) {
            SectionLabel(stringResource(Res.string.source_section_saved))
            ItemGroup {
                saved.forEach { apk ->
                    val source = AppSource.Saved(apk.id, apk.versionName)
                    item { shape -> SourceItem(source, versionLabel(apk.versionName), byteSize(apk.sizeBytes), shape, current, choose) }
                }
            }
        }
        (presence as? Presence.Installed)?.let { installed ->
            val source = AppSource.Installed(installed.versionName)
            SectionLabel(stringResource(Res.string.source_section_installed))
            ItemGroup {
                item { shape -> SourceItem(source, source.title(), stringResource(Res.string.source_installed_warning, source.version()), shape, current, choose) }
            }
        }
        if (viewModel.canChooseFit && !mount) {
            ItemGroup {
                item { shape ->
                    CheckboxItem(
                        title = stringResource(Res.string.source_any_phone),
                        checked = fit == Fit.Any,
                        onCheckedChange = { anyPhone -> session.setFit(if (anyPhone) Fit.Any else Fit.Device) },
                        shape = shape,
                        supporting = stringResource(Res.string.source_any_phone_supporting),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SourceItem(source: AppSource, title: String, supporting: String, shape: Shape, current: AppSource?, onChoose: (AppSource) -> Unit, enabled: Boolean = true) {
    val selected = source == current
    GroupedItem(
        title = title,
        supporting = supporting,
        shape = shape,
        icon = source.icon,
        selected = selected,
        enabled = enabled,
        onClick = { onChoose(source) },
        trailing = {
            if (selected) SelectedMark()
        },
    )
}
