package app.reseam.manager.ui.crashes

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Button
import app.reseam.manager.ui.components.GroupedItem
import app.reseam.manager.ui.components.IconButton
import app.reseam.manager.ui.components.IconButtonStyle
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.Loading
import app.reseam.manager.ui.components.StateMessage
import app.reseam.manager.ui.components.itemGroup
import app.reseam.manager.ui.describe
import app.reseam.manager.ui.rememberClipboardCopy
import app.reseam.manager.ui.settings.SettingsPage
import app.reseam.manager.ui.settings.pageSection
import app.reseam.manager.ui.theme.Space
import app.reseam.manager.ui.theme.extendedTypography
import app.reseam.manager.ui.versionLabel
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun CrashScreen(viewModel: CrashViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val copy = rememberClipboardCopy()
    val copyLabel = stringResource(Res.string.crash_copy)
    val loaded = state as? CrashState.Loaded
    SettingsPage(
        title = loaded?.app?.name ?: stringResource(Res.string.patched_crashes),
        onBack = onBack,
        footer = loaded?.let {
            {
                Button(
                    label = stringResource(if (viewModel.canShare) Res.string.crash_share else Res.string.crash_save),
                    onClick = viewModel::share,
                    modifier = Modifier.weight(1f),
                    icon = if (viewModel.canShare) Icons.Upload else Icons.Download,
                )
                IconButton(Icons.Copy, copyLabel, { copy(copyLabel, viewModel::report) }, style = IconButtonStyle.Tonal)
            }
        },
    ) {
        when (val current = state) {
            CrashState.Loading -> item { Loading() }
            CrashState.Gone -> item { StateMessage(Icons.Trash, stringResource(Res.string.crash_gone_title), stringResource(Res.string.crash_gone_body)) }
            is CrashState.Failed -> item { StateMessage(Icons.Warning, stringResource(Res.string.crash_failed_title), current.error.describe()) }
            is CrashState.Loaded -> {
                val report = current.report
                itemGroup {
                    item { shape ->
                        GroupedItem(
                            title = report.title(),
                            supporting = listOf(report.meta(), versionLabel(report.versionName), stringResource(Res.string.crash_process, report.process, report.pid)).joinToString("\n"),
                            shape = shape,
                            icon = report.kind.icon,
                        )
                    }
                }
                lines(Res.string.crash_trace, current.trace)
                current.log?.let { lines(Res.string.crash_log, it) }
            }
        }
    }
}

private fun LazyListScope.lines(title: StringResource, lines: List<String>) {
    pageSection(title)
    items(lines) { line ->
        Text(
            text = line,
            modifier = Modifier.fillMaxWidth().padding(vertical = Space.xxs),
            style = MaterialTheme.extendedTypography.monoExtraSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
