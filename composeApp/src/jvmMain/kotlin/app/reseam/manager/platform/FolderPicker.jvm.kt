package app.reseam.manager.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.absolutePath
import io.github.vinceglb.filekit.dialogs.openDirectoryPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
actual fun rememberFolderPicker(onResult: (Result<String>) -> Unit): FolderPicker {
    val scope = rememberCoroutineScope()
    return FolderPicker(busy = false) {
        scope.launch {
            try {
                FileKit.openDirectoryPicker()?.let { onResult(Result.success(it.absolutePath())) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onResult(Result.failure(error))
            }
        }
    }
}
