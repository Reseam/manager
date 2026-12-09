package app.reseam.manager.data

import kotlinx.serialization.Serializable

/** A site downloads come from, as the downloader service lists it. [default] is the one it answers for unless asked another. */
@Serializable
data class DownloadSite(val id: String, val name: String, val default: Boolean)

/** What one site has of an app. A null version asks for its newest. */
sealed interface SiteListing {
    fun has(version: String?): Boolean

    data object Missing : SiteListing {
        override fun has(version: String?) = false
    }

    /** The site couldn't be asked, so it's taken to have the app. */
    data object Unknown : SiteListing {
        override fun has(version: String?) = true
    }

    /** The versions of its newest uploads, all of them when [complete]. */
    data class Listed(val versions: List<String>, val complete: Boolean) : SiteListing {
        val newest: String? get() = versions.minWithOrNull(NewestFirst)

        /** Sites list newest first, so a version newer than the newest listed isn't further down. */
        override fun has(version: String?) =
            version == null || version in versions || (!complete && newest.let { it == null || !isNewerVersion(version, it) })
    }
}

class SiteListings(private val bySite: Map<DownloadSite, SiteListing>) {
    val offered: List<DownloadSite> = bySite.filterValues { it != SiteListing.Missing }.keys.toList()

    /** The site [id] names; null names the default one. */
    fun site(id: String?): DownloadSite? = bySite.keys.firstOrNull { if (id == null) it.default else it.id == id }

    fun listing(id: String?): SiteListing? = site(id)?.let(bySite::get)

    /**
     * The site to download [version] from, [preferred] when it has it. The newest version comes from a site with the
     * newest upload, since another site's newest can be far older.
     */
    fun best(version: String?, preferred: String?): DownloadSite? {
        val having = offered.filter { bySite.getValue(it).has(version) }
        val newest = having.mapNotNull(::newestOf).minWithOrNull(NewestFirst)
        val candidates = if (version == null) having.filter { newestOf(it) == newest } else having
        return candidates.firstOrNull { it == site(preferred) } ?: candidates.firstOrNull()
    }

    private fun newestOf(site: DownloadSite): String? = (bySite[site] as? SiteListing.Listed)?.newest
}
