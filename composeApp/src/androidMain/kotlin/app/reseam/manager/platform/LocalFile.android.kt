package app.reseam.manager.platform

import android.system.Os
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.absolutePath

actual val PlatformFile.enginePath: String? get() = null

// FileKit's own move needs java.nio.file from the system, which Android 7 does not have.
actual suspend fun PlatformFile.atomicMove(destination: PlatformFile) = Os.rename(absolutePath(), destination.absolutePath())
