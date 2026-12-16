package app.reseam.manager.platform

import app.reseam.manager.data.Installer

/** An app of Reseam's that the patched app [carrier] needs, carries in its assets at [asset], and can ask Manager for. */
data class HelperApp(
    val packageName: String,
    val name: String,
    val versionCode: Long,
    val installed: Boolean,
    val carrier: String,
    val asset: String,
)

interface HelperApps {
    /**
     * The helpers [packageName] carries that are missing or older on the device. While nobody is there to answer a
     * prompt, only those [installer] puts in without one.
     */
    suspend fun neededBy(packageName: String, installer: Installer): List<HelperApp>

    suspend fun install(helper: HelperApp, installer: Installer): ArtifactOutcome
}
