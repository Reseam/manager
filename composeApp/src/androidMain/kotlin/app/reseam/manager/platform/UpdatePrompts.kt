package app.reseam.manager.platform

import android.content.Context
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import app.reseam.manager.data.Installer

private const val PlayProtectConsent = "package_verifier_user_consent"

/** The oldest target Android updates without asking, as [PackageInstaller.SessionParams.setRequireUserAction] lists it. */
private val SilentUpdateTarget = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM -> Build.VERSION.SDK_INT - 2
    Build.VERSION.SDK_INT == Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> Build.VERSION_CODES.S
    Build.VERSION.SDK_INT == Build.VERSION_CODES.TIRAMISU -> Build.VERSION_CODES.R
    else -> Build.VERSION_CODES.Q
}

/**
 * Android's own prompt asks before every install until Android 12. After, Play Protect still asks about every patched
 * build, since it can't have seen one before, unless its app scanning is off: an undocumented global, -1 when off.
 * Anything else counts as on.
 */
internal fun Context.asksBeforeUpdates(installer: Installer): Boolean = when (installer) {
    Installer.Shizuku -> false
    Installer.OtherApp -> true
    Installer.Android -> Build.VERSION.SDK_INT < Build.VERSION_CODES.S || Settings.Global.getInt(contentResolver, PlayProtectConsent, 0) != -1
}

/**
 * Android updates an app without asking only for whoever installed it, and only when the app targets a recent Android.
 * The Play Store takes over as the installer when it removes one of the app's modules.
 */
internal fun Context.asksBeforeUpdating(packageName: String, installer: Installer): Boolean {
    if (asksBeforeUpdates(installer)) return true
    if (installer != Installer.Android || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    return packageManager.getInstallSourceInfo(packageName).installingPackageName != this.packageName ||
        packageManager.getApplicationInfo(packageName, 0).targetSdkVersion < SilentUpdateTarget
}
