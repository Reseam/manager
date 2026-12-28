package app.reseam.manager

import app.reseam.manager.data.AppSettingsRepository
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.AppliedPatch
import app.reseam.manager.data.BundleRef
import app.reseam.manager.data.BundleRepository
import app.reseam.manager.data.CrashReport
import app.reseam.manager.data.CrashReportRepository
import app.reseam.manager.data.Failure
import app.reseam.manager.data.PatchedApp
import app.reseam.manager.data.SettingsRepository
import app.reseam.manager.data.SigningKeyRepository
import app.reseam.manager.data.ref
import app.reseam.manager.platform.DeviceProfile
import app.reseam.manager.platform.InstalledApp
import app.reseam.manager.platform.InstalledApps
import app.reseam.manager.platform.KeyringPackage
import app.reseam.sdk.InstallMethod
import app.reseam.sdk.OptionValue
import app.reseam.sdk.PatchSelection
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.flow.first

private const val PlayServicesPackage = "com.google.android.gms"
private const val DefaultGmsCoreVendor = "app.reseam"

class DebugReports(
    private val installedApps: InstalledApps?,
    private val actions: PatchedAppActions,
    private val bundles: BundleRepository,
    private val signingKeys: SigningKeyRepository,
    private val settings: SettingsRepository,
    private val crashReports: CrashReportRepository,
    private val appSettings: AppSettingsRepository,
    private val device: DeviceProfile?,
) {
    /** Ends with the build's latest crash, if it has one. */
    suspend fun of(app: PatchedApp): String = of(app, crashReports.of(app.key).first().firstOrNull())

    @OptIn(ExperimentalTime::class)
    suspend fun of(app: PatchedApp, crash: CrashReport?): String {
        val gmsCore = "${app.gmsCoreVendor()}.android.gms"
        val installed = installedApps?.query(listOfNotNull(app.packageName, app.installedAs, KeyringPackage, gmsCore, PlayServicesPackage))
            ?.associateBy { it.packageName }
        val settings = settings.settings.value
        return buildString {
            section("Reseam Manager")
            field("Version", ManagerVersion)
            field("Engine", EngineVersion)
            field("System", listOf("os.name", "os.version", "os.arch").joinToString(" ") { System.getProperty(it).orEmpty() })
            device?.let { field("Device", "${it.model}, API ${it.sdk}, ${it.abis.joinToString(" ")}, ${it.densityDpi} dpi") }

            section("App")
            field("Name", app.name)
            field("Package", app.packageName)
            field("Patched version", app.versionName)
            field("Patched at", Instant.fromEpochMilliseconds(app.patchedAtEpochMs))
            field("Source", app.source?.describe())
            field("Install method", app.installMethod.name.lowercase())
            field("Installed as", app.installedAs)
            installed?.let {
                field("Installed version", it[app.installedAs]?.versionName ?: "not installed")
                if (app.installedAs != app.packageName) field("Original app", it[app.packageName]?.versionName ?: "not installed")
            }
            if (app.installMethod == InstallMethod.MOUNT) field("Mounted", actions.isMounted(app.packageName).yesNo)
            field("Signing key", signingKeys.info.value?.fingerprint)

            installed?.let {
                section("Google sign-in")
                field("Reseam Keyring", it[KeyringPackage].version)
                field("GmsCore ($gmsCore)", it[gmsCore].version)
                field("Google Play services", it[PlayServicesPackage].version)
            }

            section("Patches applied (${app.patches.size})")
            app.patches.forEach { item(it.describe()) }

            app.choice?.let { selection(it) }

            section("Changed in the app's Reseam settings")
            changedSettings(app).forEach { item(it) }

            section("Patch sources used")
            app.bundles.forEach { item(it.describe()) }
            if (app.unusedBundles.isNotEmpty()) {
                section("Patch sources left out")
                app.unusedBundles.forEach { id -> item(bundles.installed().firstOrNull { it.id == id }?.ref?.describe() ?: id) }
            }
            section("Patch sources now")
            bundles.installed().forEach { item(it.ref.describe()) }

            section("Settings")
            field("Update server", settings.serverUrl)
            field("Auto-update patches", settings.autoUpdateBundles.yesNo)
            field("Allow untested versions", settings.allowIncompatiblePatches.yesNo)
            field("Installer", settings.installer.name)
            field("Auto-install after patching", settings.installAfterPatching.yesNo)
            field("Keep downloads", settings.keepDownloads.yesNo)
            field("Mount with root", settings.mountWithRoot.yesNo)

            if (crash != null) {
                val detail = crashReports.detail(crash)
                section("Crash")
                field("Kind", crash.kind.name.lowercase())
                field("At", Instant.fromEpochMilliseconds(crash.atEpochMs))
                field("Version", listOfNotNull(crash.versionName, crash.versionCode?.let { "($it)" }).joinToString(" "))
                field("Process", "${crash.process} (pid ${crash.pid})")
                section("Trace")
                append(detail.trace.trimEnd()).append('\n')
                detail.log?.let {
                    section("Recent log")
                    append(it.trimEnd()).append('\n')
                }
            }
        }
    }

    private suspend fun changedSettings(app: PatchedApp): List<String> {
        val changed = try {
            appSettings.of(app.key) ?: return listOf("not reported")
        } catch (refused: Failure.RootCommandFailed) {
            return listOf("not readable without root")
        }
        return changed.flatMap { (bundle, settings) -> settings.map { (key, value) -> "$key = $value ($bundle)" } }.ifEmpty { listOf("none") }
    }
}

private fun StringBuilder.selection(selection: PatchSelection) {
    section("Selection")
    field("Preset", selection.preset.name.lowercase())
    field("Untested versions", selection.ignoreVersions.yesNo)
    list("Enabled", selection.enable)
    list("Disabled", selection.disable)
    list("Options", selection.options.flatMap { (patch, options) -> options.map { (key, value) -> "$patch.$key = ${value.describe()}" } })
    list("Profiles", selection.profiles.orEmpty().map { (bundle, profile) -> "$bundle/$profile" })
}

private fun StringBuilder.section(title: String) {
    if (isNotEmpty()) append('\n')
    append(title).append('\n')
}

private fun StringBuilder.field(label: String, value: Any?) {
    append("  ").append(label).append(": ").append(value ?: "none").append('\n')
}

private fun StringBuilder.item(text: String) {
    append("  ").append(text).append('\n')
}

private fun StringBuilder.list(label: String, values: List<String>) {
    if (values.isEmpty()) return field(label, null)
    append("  ").append(label).append(":\n")
    values.forEach { append("    ").append(it).append('\n') }
}

private val InstalledApp?.version get() = if (this == null) "not installed" else versionName ?: "installed"

private fun PatchedApp.gmsCoreVendor(): String =
    choice?.options?.values?.firstNotNullOfOrNull { (it["gmsCoreVendorGroupId"] as? OptionValue.Text)?.field0 } ?: DefaultGmsCoreVendor

private val Boolean.yesNo get() = if (this) "yes" else "no"

private fun AppSource.describe(): String = when (this) {
    is AppSource.Download -> "download"
    is AppSource.Installed -> "installed app"
    is AppSource.Saved -> "saved APK"
    is AppSource.File -> "file $path"
} + (versionName?.let { " $it" } ?: "")

private fun AppliedPatch.describe() = "$name ($bundle/$id)"

private fun BundleRef.describe() = "$name ${version ?: "unversioned"} ($id, $origin)"

private fun OptionValue.describe(): String = when (this) {
    is OptionValue.Text -> field0
    is OptionValue.Bool -> field0.yesNo
    is OptionValue.Int -> field0.toString()
    is OptionValue.Float -> field0.toString()
    is OptionValue.TextList -> field0.joinToString()
    is OptionValue.Path -> field0
}
