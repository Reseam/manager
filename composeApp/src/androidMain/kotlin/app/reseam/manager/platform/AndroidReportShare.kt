package app.reseam.manager.platform

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidReportShare(private val context: Context) : ReportShare {
    override suspend fun share(fileName: String, text: String) {
        val file = withContext(Dispatchers.IO) { context.sharedFolder().resolve(fileName).apply { writeText(text) } }
        context.shareFile(file, "text/plain")
    }
}

/** Where temporary files go that other apps read through the artifacts provider. */
internal fun Context.sharedFolder(): File = File(cacheDir, "share").apply { mkdirs() }

/** Opens the share sheet on [file], which has to be under a path the artifacts provider serves. */
internal fun Context.shareFile(file: File, type: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(type)
        .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(this, "$packageName.artifacts", file))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
