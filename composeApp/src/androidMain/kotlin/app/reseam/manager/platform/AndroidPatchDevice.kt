package app.reseam.manager.platform

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.content.pm.PackageInfoCompat
import app.reseam.patch.Device
import app.reseam.patch.InstalledPackage

/** This phone, for patches that ask what is installed on it while Manager patches an app. */
class AndroidPatchDevice(private val context: Context) : Device {
    override fun installedPackage(packageName: String): InstalledPackage? {
        val info = context.packageManager.packageInfoOrNull(packageName, PackageManager.GET_META_DATA) ?: return null
        val metaData = info.applicationInfo?.metaData ?: Bundle.EMPTY
        return InstalledPackage(
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            versionName = info.versionName,
            firstInstallTime = info.firstInstallTime,
            lastUpdateTime = info.lastUpdateTime,
            metaData = metaData.keySet().mapNotNull { key ->
                @Suppress("DEPRECATION")
                (metaData.get(key) as? String)?.let { key to it }
            }.toMap(),
        )
    }
}
