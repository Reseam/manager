package app.reseam.manager.platform

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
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

/** What [signers] needs. Android 9, 10 and 13 read an archive's certificates only for GET_SIGNATURES, then fill signingInfo from them. */
@Suppress("DEPRECATION")
internal val SignerFlags: Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
    PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
} else {
    PackageManager.GET_SIGNATURES
}

internal fun PackageInfo.signers(): Set<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
    signingInfo?.apkContentsSigners.orEmpty().toSet()
} else {
    @Suppress("DEPRECATION")
    signatures.orEmpty().toSet()
}
