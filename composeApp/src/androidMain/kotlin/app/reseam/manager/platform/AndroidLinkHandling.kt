package app.reseam.manager.platform

import android.content.Context
import android.content.Intent
import app.reseam.sdk.appLinks
import app.reseam.sdk.appLinksScript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidLinkHandling(private val context: Context) : LinkHandling {
    override suspend fun state(packageName: String, original: String?): LinkState? = withContext(Dispatchers.IO) {
        val links = context.appLinks(packageName)?.takeIf { it.declared.isNotEmpty() } ?: return@withContext null
        val held = original?.let(context::appLinks)?.takeIf { it.verified.any(links.declared::contains) }
        LinkState(links.declared, links.opening.isNotEmpty(), held?.packageName)
    }

    override suspend fun openAsRoot(packageName: String, heldBy: String?) {
        runAsRoot("sh", appLinksScript(packageName, heldBy)) {}
    }

    override fun openSettings(packageName: String) {
        val links = context.appLinks(packageName) ?: return
        context.startActivity(links.settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
