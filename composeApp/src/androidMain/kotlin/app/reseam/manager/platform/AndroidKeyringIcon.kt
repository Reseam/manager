package app.reseam.manager.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val KeyringPackage = "app.reseam.keyring"
private const val Authority = "app.reseam.keyring.launcher"

/** Only an app can change its own icon, so Reseam Keyring does it when Manager asks. */
class AndroidKeyringIcon(private val context: Context) : KeyringIcon {
    override suspend fun isShown(): Boolean? = withContext(Dispatchers.IO) {
        val packages = context.packageManager
        packages.resolveContentProvider(Authority, 0)?.let {
            packages.getComponentEnabledSetting(ComponentName(KeyringPackage, "$KeyringPackage.Launcher")) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
    }

    override suspend fun show(shown: Boolean) {
        withContext(Dispatchers.IO) {
            context.contentResolver.call(Uri.parse("content://$Authority"), "show", null, Bundle().apply { putBoolean("shown", shown) })
        }
    }
}
