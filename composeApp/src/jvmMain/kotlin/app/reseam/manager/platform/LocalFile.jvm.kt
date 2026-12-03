package app.reseam.manager.platform

import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.absolutePath
import io.github.vinceglb.filekit.atomicMove as fileKitAtomicMove

actual val PlatformFile.enginePath: String? get() = absolutePath()

actual suspend fun PlatformFile.atomicMove(destination: PlatformFile) = fileKitAtomicMove(destination)
