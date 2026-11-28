package app.reseam.manager.ui.crashes

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import app.reseam.manager.data.CrashKind
import app.reseam.manager.data.CrashReport
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.localDateTime
import org.jetbrains.compose.resources.stringResource

val CrashKind.icon: ImageVector
    get() = when (this) {
        CrashKind.Java -> Icons.CircleAlert
        CrashKind.Native -> Icons.CircleX
        CrashKind.Anr -> Icons.CircleDashed
    }

@Composable
fun CrashKind.label(): String = stringResource(
    when (this) {
        CrashKind.Java -> Res.string.crash_kind_java
        CrashKind.Native -> Res.string.crash_kind_native
        CrashKind.Anr -> Res.string.crash_kind_anr
    },
)

@Composable
fun CrashReport.title(): String = headline.ifEmpty { kind.label() }

@Composable
fun CrashReport.meta(): String = stringResource(Res.string.crash_meta, kind.label(), localDateTime(atEpochMs))
