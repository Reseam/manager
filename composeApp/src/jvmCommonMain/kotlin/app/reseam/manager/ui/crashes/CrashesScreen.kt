package app.reseam.manager.ui.crashes

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Chevron
import app.reseam.manager.ui.components.GroupedItem
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.Loading
import app.reseam.manager.ui.components.StateMessage
import app.reseam.manager.ui.components.itemGroup
import app.reseam.manager.ui.nav.Route
import app.reseam.manager.ui.settings.SettingsPage
import app.reseam.manager.ui.theme.Space
import app.reseam.manager.ui.versionLabel
import org.jetbrains.compose.resources.stringResource

@Composable
fun CrashesScreen(viewModel: CrashesViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    val name by viewModel.name.collectAsStateWithLifecycle()
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    SettingsPage(stringResource(Res.string.patched_crashes), onBack) {
        val current = reports
        when {
            current == null -> item { Loading() }
            current.isEmpty() -> item { StateMessage(Icons.CircleCheck, stringResource(Res.string.crashes_empty_title), stringResource(Res.string.crashes_empty_body, name)) }
            else -> {
                itemGroup {
                    current.forEach { report ->
                        item(key = report.id) { shape ->
                            GroupedItem(
                                title = report.title(),
                                supporting = "${report.meta()}\n${versionLabel(report.versionName)}",
                                shape = shape,
                                icon = report.kind.icon,
                                onClick = { onOpen(Route.Crash(report.id)) },
                                trailing = { Chevron() },
                            )
                        }
                    }
                }
                itemGroup(top = Space.md) {
                    item { shape ->
                        GroupedItem(stringResource(Res.string.crashes_delete), shape, icon = Icons.Trash, titleColor = MaterialTheme.colorScheme.error, onClick = viewModel::deleteAll)
                    }
                }
            }
        }
    }
}
