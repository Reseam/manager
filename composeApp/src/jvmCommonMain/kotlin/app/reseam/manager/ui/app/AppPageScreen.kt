package app.reseam.manager.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.reseam.manager.PatchEditor
import app.reseam.manager.data.CommunityBundle
import app.reseam.manager.data.PatchedAppKey
import app.reseam.manager.resources.*
import app.reseam.manager.ui.HumanCheckSheet
import app.reseam.manager.ui.ReplaceDialog
import app.reseam.manager.ui.UpdateStoppedDialog
import app.reseam.manager.ui.components.AppHeader
import app.reseam.manager.ui.components.BottomBarLayout
import app.reseam.manager.ui.components.Button
import app.reseam.manager.ui.components.ConfirmDialog
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.TopBar
import app.reseam.manager.ui.nav.ContainerEnd
import app.reseam.manager.ui.nav.Route
import app.reseam.manager.ui.nav.SharedKeys
import app.reseam.manager.ui.nav.sharedContainer
import app.reseam.manager.ui.theme.Layout
import app.reseam.manager.ui.theme.Radius
import app.reseam.manager.ui.theme.Space
import app.reseam.manager.ui.updateAction
import app.reseam.manager.ui.versionLabel
import org.jetbrains.compose.resources.stringResource

private data class AskedSources(val editor: PatchEditor, val addable: Map<String, CommunityBundle>)

@Composable
fun AppPageScreen(viewModel: AppPageViewModel, onBack: () -> Unit, onSelectPatches: () -> Unit, onRun: (Route.Run) -> Unit, onCrashes: (PatchedAppKey) -> Unit) {
    val session = viewModel.session
    val app by session.app.collectAsStateWithLifecycle()
    val source by session.source.collectAsStateWithLifecycle()
    val editor by session.editor.collectAsStateWithLifecycle()
    val versions by session.versions.collectAsStateWithLifecycle()
    val mount by session.mount.collectAsStateWithLifecycle()
    val fit by session.fit.collectAsStateWithLifecycle()
    val edited by session.edited.collectAsStateWithLifecycle()
    val builds by viewModel.builds.collectAsStateWithLifecycle()
    val canMount by viewModel.canMount.collectAsStateWithLifecycle()
    val busy by viewModel.tasks.busy.collectAsStateWithLifecycle()
    val updatingPatches by viewModel.updatingPatches.collectAsStateWithLifecycle()
    val presence by viewModel.presence.collectAsStateWithLifecycle()
    val update by viewModel.update.collectAsStateWithLifecycle()
    val crashes by viewModel.crashes.collectAsStateWithLifecycle()
    val addable by session.addable.collectAsStateWithLifecycle()
    val addingSources by viewModel.addingSources.collectAsStateWithLifecycle()
    // The patch choice and the listed sources as they were when Patch was tapped, so the dialog stays put while its sources are added:
    // an added source leaves the listed ones, while a listing that loads later still shows.
    var neededSources by remember { mutableStateOf<AskedSources?>(null) }
    var choosingSource by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<PatchedAppKey?>(null) }
    var checking by remember { mutableStateOf<String?>(null) }
    var stopped by remember { mutableStateOf(false) }
    val askRunPermissions = rememberRunPermissionRequest(viewModel::shouldAskRunPermissions, viewModel::runPermissionsAsked)

    Column(
        Modifier
            .fillMaxSize()
            .sharedContainer(SharedKeys.app(app.packageName), RoundedCornerShape(Radius.xl), ContainerEnd.Opened)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Box {
            AppHeader(app, presence?.label())
            TopBar(title = null, onBack = onBack)
        }
        BottomBarLayout(
            bar = {
                // An update takes the app's last patches and its own source, so once the user changes either, the button runs the page.
                val pending = update?.takeIf { !edited || !it.startable }
                if (pending != null) {
                    Button(
                        label = stringResource(updateAction(pending)),
                        onClick = {
                            when {
                                pending.humanCheck != null -> checking = pending.humanCheck
                                pending.error != null -> stopped = true
                                else -> viewModel.startUpdate()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        icon = Icons.Refresh,
                        enabled = pending.startable && busy == null && !updatingPatches,
                        loading = !pending.startable,
                    )
                } else {
                    Button(
                        label = stringResource(if (builds.isNotEmpty()) Res.string.app_patch_again else Res.string.app_patch),
                        onClick = {
                            val waiting = editor?.takeIf { it.waiting.isNotEmpty() }
                            if (waiting != null) {
                                neededSources = AskedSources(waiting, addable)
                            } else {
                                askRunPermissions()
                                viewModel.run()?.let(onRun)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        icon = Icons.Hammer,
                        enabled = busy == null && !updatingPatches && editor?.runnable == true && source != null,
                    )
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(topStart = Radius.md, topEnd = Radius.md)).background(MaterialTheme.colorScheme.surface),
        ) { padding ->
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(start = Layout.margin, end = Layout.margin, top = Space.xxl, bottom = Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                builds.forEach { build ->
                    PatchedSection(build, viewModel, crashes[build.app.key].orEmpty(), onCrashes = { onCrashes(build.app.key) }, onRemove = { removing = build.app.key })
                }
                SetupSection(session, canMount, onSelectPatches, onChooseSource = { choosingSource = true })
            }
        }
    }

    val shown = update
    val error = shown?.error
    if (stopped && error != null) UpdateStoppedDialog(shown, error, onRetry = viewModel::startUpdate, onDismiss = { stopped = false })
    neededSources?.let { asked ->
        NeededSourcesDialog(
            editor = asked.editor,
            addable = asked.addable + addable,
            adding = addingSources,
            onAdd = {
                askRunPermissions()
                viewModel.addSourcesAndRun(
                    onRun = {
                        neededSources = null
                        onRun(it)
                    },
                    onOptionsNeeded = {
                        neededSources = null
                        onSelectPatches()
                    },
                )
            },
            onWithout = {
                neededSources = null
                askRunPermissions()
                viewModel.run()?.let(onRun)
            },
            onDismiss = { neededSources = null },
        )
    }
    checking?.let { url ->
        HumanCheckSheet(
            url,
            onVerified = {
                checking = null
                viewModel.startUpdate()
            },
            onDismiss = { checking = null },
        )
    }
    if (choosingSource) {
        val saved by viewModel.savedApks.collectAsStateWithLifecycle()
        SourceSheet(
            current = source,
            versions = versions,
            saved = saved,
            installed = presence as? Presence.Installed,
            fit = fit.takeIf { viewModel.canChooseFit && !mount },
            onFit = session::setFit,
            onChoose = {
                session.choose(it)
                choosingSource = false
            },
            onDismiss = { choosingSource = false },
        )
    }
    viewModel.tasks.pending.collectAsStateWithLifecycle().value?.let { ReplaceDialog(app.name, it.conflict.newer, viewModel.tasks::replace, viewModel.tasks::keepInstalled) }
    builds.firstOrNull { it.app.key == removing }?.let { build ->
        ConfirmDialog(
            headline = stringResource(Res.string.remove_title, app.name),
            body = stringResource(if (build.status.mount == MountStatus.Mounted) Res.string.remove_body_mounted else Res.string.remove_body),
            icon = Icons.Trash,
            confirm = stringResource(Res.string.remove),
            onConfirm = { viewModel.remove(build.app.key, onBack) },
            onDismiss = { removing = null },
        )
    }
}

@Composable
private fun Presence.label(): String = when (this) {
    is Presence.Installed -> versionLabel(versionName)
    Presence.NotInstalled -> stringResource(Res.string.app_not_installed)
}
