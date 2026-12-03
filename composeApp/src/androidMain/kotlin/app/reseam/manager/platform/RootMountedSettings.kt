package app.reseam.manager.platform

class RootMountedSettings : MountedSettings {
    override suspend fun read(packageName: String): String? =
        runAsRoot("sh", "cat '/data/data/$packageName/no_backup/reseam-settings.json' 2>/dev/null; true\n") { it.readBytes().decodeToString() }.ifBlank { null }
}
