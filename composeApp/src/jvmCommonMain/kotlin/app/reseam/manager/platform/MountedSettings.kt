package app.reseam.manager.platform

/** A mounted build can't call Manager, so what it wrote about its settings is read as root. */
fun interface MountedSettings {
    /** Null when the app hasn't written any. */
    suspend fun read(packageName: String): String?
}
