package app.reseam.manager.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.reseam.manager.ManagerVersion
import app.reseam.manager.ReseamApplication
import app.reseam.manager.resources.Res
import app.reseam.manager.resources.notify_manager_updated_body
import app.reseam.manager.resources.notify_manager_updated_title
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/** Android installs a Manager update silently, so the new Manager tells the user it replaced the old one. */
class ManagerReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val settings = (context.applicationContext as ReseamApplication).graph.settings
        if (settings.settings.value.autoInstalledManager != ManagerVersion) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                UpdateNotifications(context).managerUpdate(
                    getString(Res.string.notify_manager_updated_title),
                    getString(Res.string.notify_manager_updated_body, ManagerVersion),
                )
                settings.update { it.copy(autoInstalledManager = null) }
            } finally {
                pending.finish()
            }
        }
    }
}
