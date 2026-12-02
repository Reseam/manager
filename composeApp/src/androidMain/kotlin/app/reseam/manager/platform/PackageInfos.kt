package app.reseam.manager.platform

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build

/** The installed package [packageName], or null when it is not installed or not visible. */
fun PackageManager.packageInfoOrNull(packageName: String, flags: Int = 0): PackageInfo? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
    } else {
        @Suppress("DEPRECATION")
        getPackageInfo(packageName, flags)
    }
} catch (_: PackageManager.NameNotFoundException) {
    null
}
