package app.reseam.manager.ui.app

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.reseam.manager.UpdateStatus
import app.reseam.manager.data.CrashReport
import app.reseam.manager.resources.*
import app.reseam.manager.ui.ArtifactTask
import app.reseam.manager.ui.components.Chevron
import app.reseam.manager.ui.components.GroupedItem
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.ItemGroup
import app.reseam.manager.ui.components.SectionLabel
import app.reseam.manager.ui.components.SwitchItem
import app.reseam.manager.ui.deliverIcon
import app.reseam.manager.ui.deliverLabel
import app.reseam.manager.ui.localDateTime
import app.reseam.manager.ui.shareLabel
import app.reseam.manager.ui.theme.Space
import app.reseam.sdk.InstallMethod
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ColumnScope.PatchedSection(build: BuildState, viewModel: AppPageViewModel, crashes: List<CrashReport>, onCrashes: () -> Unit, onRemove: () -> Unit) {
    val (app, status) = build
    val (outputExists, installed, mount) = status
    val job by viewModel.tasks.busy.collectAsStateWithLifecycle()
    val update by viewModel.update.collectAsStateWithLifecycle()
    val idle = job == null && update?.status !is UpdateStatus.Installing
    val busy = job?.takeIf { it.build == app.key }?.task
    SectionLabel(stringResource(if (app.installMethod == InstallMethod.MOUNT) Res.string.app_patched_mount else Res.string.app_patched))
    ItemGroup(Modifier.padding(bottom = Space.sm)) {
        if (installed != null && viewModel.canOpenApps) {
            item { shape ->
                GroupedItem(stringResource(Res.string.patched_open, app.name), shape, icon = Icons.ExternalLink, enabled = idle, onClick = { viewModel.openPatched(app) })
            }
        }
        if (app.installMethod == InstallMethod.MOUNT) {
            item { shape ->
                SwitchItem(
                    title = stringResource(Res.string.app_mount),
                    checked = mount == MountStatus.Mounted,
                    onCheckedChange = { if (it) viewModel.tasks.mount(app.key) else viewModel.tasks.unmount(app.key) },
                    shape = shape,
                    supporting = when (val status = mount) {
                        MountStatus.Mounted -> stringResource(Res.string.mount_on)
                        MountStatus.NotInstalled -> stringResource(Res.string.mount_not_installed, app.name)
                        is MountStatus.Updated -> stringResource(Res.string.mount_updated, status.installedVersion.orEmpty())
                        MountStatus.NotMounted, MountStatus.Checking -> stringResource(Res.string.mount_off)
                    },
                    icon = Icons.Layers,
                    enabled = idle && (mount == MountStatus.Mounted || mount == MountStatus.NotMounted && outputExists),
                )
            }
        } else if (outputExists) {
            item { shape ->
                GroupedItem(
                    title = viewModel.artifactKind.deliverLabel(),
                    supporting = pluralStringResource(Res.plurals.patched_summary, app.patches.size, app.patches.size, app.versionName.orEmpty()),
                    shape = shape,
                    icon = viewModel.artifactKind.deliverIcon,
                    enabled = idle,
                    loading = busy == ArtifactTask.Deliver,
                    onClick = { viewModel.tasks.deliver(app.key) },
                )
            }
        }
        if (outputExists) {
            item { shape ->
                GroupedItem(
                    title = viewModel.artifactKind.shareLabel(),
                    supporting = app.nativeAbi?.let { stringResource(Res.string.patched_share_this_phone) },
                    shape = shape,
                    icon = Icons.Upload,
                    enabled = idle,
                    loading = busy == ArtifactTask.Share,
                    onClick = { viewModel.tasks.share(app.key) },
                )
            }
        }
        if (crashes.isNotEmpty()) {
            item { shape ->
                GroupedItem(
                    title = stringResource(Res.string.patched_crashes),
                    supporting = pluralStringResource(Res.plurals.patched_crashes_supporting, crashes.size, crashes.size, localDateTime(crashes.first().atEpochMs)),
                    shape = shape,
                    icon = Icons.CircleAlert,
                    onClick = onCrashes,
                    trailing = { Chevron() },
                )
            }
        }
        item { shape ->
            GroupedItem(
                title = stringResource(Res.string.patched_debug),
                supporting = stringResource(Res.string.patched_debug_supporting),
                shape = shape,
                icon = Icons.FileText,
                onClick = { viewModel.exportDebugReport(app) },
            )
        }
        item { shape ->
            GroupedItem(
                title = stringResource(Res.string.patched_remove),
                shape = shape,
                icon = Icons.Trash,
                titleColor = MaterialTheme.colorScheme.error,
                enabled = idle,
                loading = busy == ArtifactTask.Remove,
                onClick = onRemove,
            )
        }
    }
}
