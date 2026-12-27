package app.reseam.manager.ui.app

import app.reseam.manager.data.PatchedApp
import app.reseam.manager.platform.InstalledApp
import app.reseam.manager.platform.Transfer

sealed interface MountStatus {
    data object Checking : MountStatus
    data object Mounted : MountStatus
    data object NotMounted : MountStatus
    data object NotInstalled : MountStatus

    data class Updated(val installedVersion: String?) : MountStatus
}

/** What the device says about a patched build. */
data class BuildStatus(val outputExists: Boolean = false, val installed: InstalledApp? = null, val mount: MountStatus = MountStatus.Checking)

/** Adding the sources waiting patches need, with the download of the one being added. */
data class AddingSources(val transfer: Transfer? = null)

data class BuildState(val app: PatchedApp, val status: BuildStatus)

sealed interface Presence {
    data class Installed(val versionName: String?) : Presence
    data object NotInstalled : Presence
}
