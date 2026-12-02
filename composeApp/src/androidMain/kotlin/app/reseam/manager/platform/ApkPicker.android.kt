package app.reseam.manager.platform

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.vinceglb.filekit.PlatformFile

/** Containers have no registered type, so each app that saves one picks its own; the engine checks what was picked. */
private val AnyFile = arrayOf("*/*")

@Composable
actual fun rememberApkPicker(onResult: (Result<PlatformFile?>) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onResult(runCatching { uri?.let(::PlatformFile) })
    }
    return remember(launcher) {
        {
            launcher.launch(AnyFile)
        }
    }
}
