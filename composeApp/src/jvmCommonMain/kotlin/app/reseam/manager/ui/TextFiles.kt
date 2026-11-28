package app.reseam.manager.ui

import app.reseam.manager.Notice
import app.reseam.manager.Notices
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.sink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.writeString

/** [text] is only made once the user has chosen where to save it. */
suspend fun Notices.saveText(suggestedName: String, text: suspend () -> String) {
    val file = FileKit.openFileSaver(suggestedName = suggestedName, defaultExtension = "txt") ?: return
    val content = text()
    withContext(Dispatchers.IO) { file.sink().buffered().use { it.writeString(content) } }
    post(Notice.Saved(file.name))
}
