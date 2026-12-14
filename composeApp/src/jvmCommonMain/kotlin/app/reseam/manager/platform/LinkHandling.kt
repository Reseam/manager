package app.reseam.manager.platform

/** [heldBy]: an installed original whose verified links win until its own links are off. */
data class LinkState(val domains: Set<String>, val opening: Boolean, val heldBy: String?)

interface LinkHandling {
    /** Null before Android 12 and for apps without web links. */
    suspend fun state(packageName: String, original: String?): LinkState?

    suspend fun openAsRoot(packageName: String, heldBy: String?)

    fun openSettings(packageName: String)
}
