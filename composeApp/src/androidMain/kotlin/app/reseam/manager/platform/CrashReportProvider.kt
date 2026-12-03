package app.reseam.manager.platform

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import app.reseam.manager.ReseamApplication
import app.reseam.manager.data.CrashDelivery
import app.reseam.manager.data.CrashKind
import app.reseam.manager.data.PatchedApp
import app.reseam.sdk.InstallMethod
import app.reseam.sdk.certificateFingerprint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

private const val ReportMethod = "report"
private const val SettingsMethod = "settings"
private const val ContractVersion = 1

/**
 * Takes crash reports from patched apps, whose Reseam runtime calls [ReportMethod] with the report's fields as extras,
 * and their changed settings, which it sends with [SettingsMethod]. Any app can call it, so only builds in the library are heard: see [reporting].
 */
class CrashReportProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        require(method == ReportMethod || method == SettingsMethod) { "Unknown method $method" }
        requireNotNull(extras) { "No report" }
        require(extras.getInt("version") == ContractVersion) { "Unknown report version ${extras.getInt("version")}" }
        val context = checkNotNull(context)
        val graph = (context.applicationContext as ReseamApplication).awaitGraph()
        val callers = context.packageManager.getPackagesForUid(Binder.getCallingUid()).orEmpty().map { CallingPackage(it, context.signer(it)) }
        runBlocking {
            val app = graph.patchedApps.apps.first().reporting(callers, graph.signingKeys.info.value?.fingerprint)
                ?: throw SecurityException("Not an app Reseam Manager patched")
            when (method) {
                ReportMethod -> context.notifyCrash(app, graph.crashReports.add(app.key, extras.delivery()))
                SettingsMethod -> graph.appSettings.put(app.key, checkNotNull(extras.getString("settings")))
            }
        }
        return null
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

private fun Bundle.delivery(): CrashDelivery {
    val kind = checkNotNull(getString("kind"))
    return CrashDelivery(
        kind = CrashKind.entries.single { it.name.lowercase() == kind },
        atEpochMs = getLong("time"),
        pid = getInt("pid"),
        process = checkNotNull(getString("process")),
        versionName = getString("versionName"),
        versionCode = getLong("versionCode"),
        trace = checkNotNull(getString("trace")),
        log = getString("log"),
        description = getString("description"),
    )
}

private fun Context.signer(packageName: String): String? {
    val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
    }
    return signatures?.singleOrNull()?.let { certificateFingerprint(it.toByteArray()) }
}

/** A package of the app calling Manager, with the fingerprint of the certificate it is signed with. */
private data class CallingPackage(val packageName: String, val signer: String?)

/**
 * The installed build that [callers] run, only when it is signed with Manager's key ([signer]), so no other app can
 * report under its name. Mounted builds don't call: Manager reads their crashes from Android's logs.
 */
private fun List<PatchedApp>.reporting(callers: List<CallingPackage>, signer: String?): PatchedApp? = signer?.let {
    firstOrNull { app -> app.installMethod == InstallMethod.INSTALL && callers.any { it.packageName == app.installedAs && it.signer == signer } }
}
