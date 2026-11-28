package app.reseam.manager.platform

import app.reseam.manager.data.Failure
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** `--mount-master` runs [script] in the mount namespace every app sees, where mounts take effect. */
internal suspend fun <T> runAsRoot(shell: String, script: String, read: (InputStream) -> T): T = withContext(Dispatchers.IO) {
    val process = ProcessBuilder("su", "--mount-master", "-c", shell).start()
    process.outputStream.bufferedWriter().use { it.write(script) }
    val result = process.inputStream.use(read)
    val errors = process.errorStream.bufferedReader().use { it.readText() }
    if (process.waitFor() != 0) throw Failure.RootCommandFailed(errors.trim())
    result
}
