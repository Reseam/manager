package app.reseam.manager.platform

import androidx.compose.runtime.Composable

class FolderPicker(val busy: Boolean, val pick: () -> Unit)

/** Gives the path the engine reads the picked folder at, which on Android is Manager's own copy of it. */
@Composable
expect fun rememberFolderPicker(onResult: (Result<String>) -> Unit): FolderPicker
