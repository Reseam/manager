package app.reseam.manager.data

import app.reseam.manager.sdk.declared
import app.reseam.manager.sdk.universal
import app.reseam.sdk.PatchMetadata

data class CatalogApp(val packageName: String, val patchCount: Int, val versions: List<VersionOption>)

data class Catalog(val sources: Int, val apps: List<CatalogApp>, val universal: Int) {
    fun find(packageName: String): CatalogApp? = apps.firstOrNull { it.packageName == packageName }

    fun versions(packageName: String): List<VersionOption> = find(packageName)?.versions ?: listOf(VersionOption(null, 0, emptyList()))

    companion object {
        /** [official] is the id of the official source. */
        fun of(patches: Map<String, List<PatchMetadata>>, official: String?): Catalog {
            val visible = patches.values.flatten().filter { !it.spec.hidden }
            val apps = visible.flatMap { it.declared }.groupingBy { it.`package` }.eachCount()
                .map { (packageName, count) -> CatalogApp(packageName, count, versionOptions(patches, packageName, official)) }
                .sortedByDescending { it.patchCount }
            return Catalog(patches.size, apps, visible.count { it.universal })
        }
    }
}
