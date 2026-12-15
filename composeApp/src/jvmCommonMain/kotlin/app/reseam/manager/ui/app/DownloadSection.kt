package app.reseam.manager.ui.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import app.reseam.manager.data.AndroidFit
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.DownloadSite
import app.reseam.manager.data.SiteListings
import app.reseam.manager.data.VersionOption
import app.reseam.manager.data.recommended
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Icons
import app.reseam.manager.ui.components.ItemGroup
import app.reseam.manager.ui.components.SectionLabel
import app.reseam.manager.ui.components.SelectedMark
import app.reseam.manager.ui.components.Spinner
import app.reseam.manager.ui.theme.Sizes
import app.reseam.manager.ui.theme.Space
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The versions to download, from the site picked beside the label. [listings] is null while the sites are asked. */
@Composable
internal fun DownloadSection(current: AppSource?, versions: List<VersionOption>, listings: SiteListings?, onChoose: (AppSource) -> Unit) {
    val recommended = versions.recommended()
    val mixed = versions.flatMap { it.sources }.distinct().size > 1
    var picked by remember { mutableStateOf<DownloadSite?>(null) }
    val currentId = (current as? AppSource.Download)?.site
    val site = picked ?: listings?.siteWithApp(currentId)
    // The default site stays unnamed, as the recommended download has it.
    val siteId = if (site == listings?.site(currentId)) currentId else site?.id
    val listing = site?.let { listings?.listing(it) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionLabel(stringResource(Res.string.source_section_download), Modifier.weight(1f))
        SiteMenu(site, listings?.offered.orEmpty(), checking = listings == null, onPick = { picked = it })
    }
    ItemGroup {
        versions.forEach { option ->
            val source = AppSource.Download(option.versionName, siteId)
            val missing = listing?.has(option.versionName) == false
            item { shape ->
                val count = if (option.patchCount == 0) stringResource(Res.string.source_any_app_only) else pluralStringResource(Res.plurals.source_supported, option.patchCount, option.patchCount)
                val android = option.android
                val version = option.versionName ?: stringResource(Res.string.source_newest)
                SourceItem(
                    source = source,
                    title = if (mixed && option.sources.isNotEmpty()) stringResource(Res.string.source_version_from, version, option.sources.joinToString()) else version,
                    supporting = when {
                        site != null && missing -> stringResource(Res.string.source_not_on_site, site.name)
                        android is AndroidFit.Needs -> stringResource(Res.string.source_needs_android_count, android.android, count)
                        option.versionName in recommended -> stringResource(Res.string.source_recommended_count, count)
                        else -> count
                    },
                    shape = shape,
                    current = current,
                    onChoose = onChoose,
                    enabled = !missing,
                )
            }
        }
    }
}

/** The site downloads come from, beside the section's label. Only sites that have the app are offered, so with one there's nothing to pick. */
@Composable
private fun SiteMenu(site: DownloadSite?, offered: List<DownloadSite>, checking: Boolean, onPick: (DownloadSite) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val choosable = offered.any { it != site }
    val colors = MaterialTheme.colorScheme
    Box {
        Row(
            Modifier.clip(CircleShape).clickable(enabled = choosable, role = Role.DropdownList) { open = true }.padding(horizontal = Space.sm, vertical = Space.xs),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                checking -> Spinner(Modifier.size(Sizes.iconSm), color = colors.onSurfaceVariant)
                site != null -> Text(site.name, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
            if (choosable) Icon(Icons.ChevronDown, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(Sizes.iconSm))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.surfaceContainerHigh) {
            offered.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.name, style = MaterialTheme.typography.bodyLarge) },
                    onClick = {
                        onPick(option)
                        open = false
                    },
                    trailingIcon = { if (option == site) SelectedMark() },
                )
            }
        }
    }
}
