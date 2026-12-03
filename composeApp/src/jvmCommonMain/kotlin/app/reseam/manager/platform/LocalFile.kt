package app.reseam.manager.platform

import io.github.vinceglb.filekit.PlatformFile

expect val PlatformFile.enginePath: String?

/** Puts this file in the place of [destination] in one step. */
expect suspend fun PlatformFile.atomicMove(destination: PlatformFile)
