package app.reseam.manager.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import app.reseam.manager.data.AndroidFit
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.SiteListings
import app.reseam.manager.data.VersionOption
import app.reseam.manager.data.recommended
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.versionLabel
import java.io.File
import org.jetbrains.compose.resources.stringResource

val AppSource.icon: ImageVector
    get() = when (this) {
        is AppSource.Download -> Icons.Download
        is AppSource.Installed -> Icons.Phone
        is AppSource.Saved -> Icons.Package
        is AppSource.File -> Icons.FolderOpen
    }

@Composable
fun AppSource.title(): String = when (this) {
    is AppSource.Download -> versionName?.let { stringResource(Res.string.source_download, it) } ?: stringResource(Res.string.source_download_newest)
    is AppSource.Installed -> stringResource(Res.string.source_installed)
    is AppSource.Saved -> stringResource(Res.string.source_saved)
    is AppSource.File -> File(path).name
}

@Composable
internal fun AppSource.version(): String =
    if (this is AppSource.Download && versionName == null) stringResource(Res.string.source_newest) else versionLabel(versionName)

@Composable
fun AppSource.supporting(versions: List<VersionOption>, listings: SiteListings?): String = when (this) {
    is AppSource.Download -> {
        val fit = when (val android = versions.firstOrNull { it.versionName == versionName }?.android) {
            is AndroidFit.Needs -> stringResource(Res.string.source_needs_android, android.android)
            else -> if (versionName in versions.recommended()) stringResource(Res.string.source_recommended) else version()
        }
        listings?.site(site)?.let { stringResource(Res.string.source_from_site, fit, it.name) } ?: fit
    }
    is AppSource.Installed -> stringResource(Res.string.source_installed_supporting, version())
    is AppSource.Saved, is AppSource.File -> version()
}
