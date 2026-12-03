package app.reseam.manager.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.reseam.manager.data.Failure
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

private const val MaxFiles = 2000
private const val MaxBytes = 64L * 1024 * 1024

@Composable
actual fun rememberFolderPicker(onResult: (Result<String>) -> Unit): FolderPicker {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val report by rememberUpdatedState(onResult)
    var copying by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            copying = true
            try {
                report(Result.success(runInterruptible(Dispatchers.IO) { FolderCopy(context, tree).run() }.path))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                report(Result.failure(error))
            } finally {
                copying = false
            }
        }
    }
    return FolderPicker(copying) { launcher.launch(null) }
}

/** A copy of [tree] in Manager's storage, which the engine reads by path. Picking the folder again replaces its copy. */
private class FolderCopy(private val context: Context, private val tree: Uri) {
    private var files = 0
    private var bytes = 0L

    fun run(): File {
        val copies = File(context.filesDir, "option-folders")
        val id = UUID.nameUUIDFromBytes(tree.toString().toByteArray()).toString()
        val staging = File(copies, "$id.tmp")
        val destination = File(copies, id)
        staging.deleteRecursively()
        try {
            val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val name = documents(root).single().fileName
            copyChildren(DocumentsContract.getTreeDocumentId(tree), File(staging, name))
            destination.deleteRecursively()
            if (!staging.renameTo(destination)) throw IOException("Could not move $staging to $destination")
            return File(destination, name)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun copyChildren(parentId: String, directory: File) {
        directory.mkdirs()
        documents(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)).forEach { document ->
            val target = File(directory, document.fileName)
            if (document.mimeType == Document.MIME_TYPE_DIR) copyChildren(document.id, target) else copyFile(document.id, target)
        }
    }

    private fun copyFile(id: String, target: File) {
        if (++files > MaxFiles) throw Failure.FolderTooBig()
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Could not read $uri")
        input.use {
            target.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = it.read(buffer)
                    if (read < 0) break
                    bytes += read
                    if (bytes > MaxBytes) throw Failure.FolderTooBig()
                    output.write(buffer, 0, read)
                }
            }
        }
    }

    private fun documents(uri: Uri): List<PickedDocument> {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val cursor = context.contentResolver.query(uri, columns, null, null, null) ?: throw IOException("Could not list $uri")
        return cursor.use { generateSequence { if (it.moveToNext()) PickedDocument(it.getString(0), it.getString(1), it.getString(2)) else null }.toList() }
    }
}

/** The app serving the folder chooses [displayName], so it can't be trusted to stay inside the copy. */
private class PickedDocument(val id: String, displayName: String, val mimeType: String) {
    val fileName = displayName.replace('/', '_').let { if (it == "." || it == "..") "_" else it }
}
