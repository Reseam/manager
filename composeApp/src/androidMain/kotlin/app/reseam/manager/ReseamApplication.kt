package app.reseam.manager

import android.app.Application
import android.os.Build
import android.system.Os
import app.reseam.manager.platform.AndroidApkPresentationReader
import app.reseam.manager.platform.AndroidBackgroundRun
import app.reseam.manager.platform.AndroidInstalledApps
import app.reseam.manager.platform.AndroidHelperApps
import app.reseam.manager.platform.AndroidKeyringIcon
import app.reseam.manager.platform.AndroidLinkHandling
import app.reseam.manager.platform.AndroidInstaller
import app.reseam.manager.platform.AndroidPatchDevice
import app.reseam.manager.platform.AndroidReportShare
import app.reseam.manager.platform.AndroidSourceSession
import app.reseam.manager.platform.ApkManagerInstaller
import app.reseam.manager.platform.DeviceProfile
import app.reseam.manager.platform.RootAppMounter
import app.reseam.manager.platform.RootCrashLogs
import app.reseam.manager.platform.RootMountedSettings
import app.reseam.manager.platform.ScreenState
import app.reseam.manager.platform.WorkBackgroundUpdates
import app.reseam.manager.platform.applyLanguage
import app.reseam.manager.platform.createNotificationChannels
import app.reseam.sdk.ReseamAndroidHost
import io.github.vinceglb.filekit.PlatformFile
import java.util.concurrent.CountDownLatch

class ReseamApplication : Application() {
    lateinit var graph: AppGraph
        private set
    private val created = CountDownLatch(1)

    /** Other apps can call Manager's content providers before [onCreate] has made the graph. */
    fun awaitGraph(): AppGraph {
        created.await()
        return graph
    }

    override fun onCreate() {
        super.onCreate()
        // The engine writes scratch files through the C temp dir, which Android leaves unset.
        Os.setenv("TMPDIR", cacheDir.absolutePath, true)
        ReseamAndroidHost.setClassLoader(classLoader)
        ReseamAndroidHost.setDevice(AndroidPatchDevice(this))
        val screen = ScreenState(this)
        val installer = AndroidInstaller(this, screen)
        graph = AppGraph(
            dataDirectory = PlatformFile(filesDir),
            cacheDirectory = PlatformFile(cacheDir),
            installedApps = AndroidInstalledApps(this),
            artifactAction = installer,
            mounter = RootAppMounter(this),
            presentation = AndroidApkPresentationReader(this),
            sourceSession = AndroidSourceSession(this),
            device = DeviceProfile("${Build.MANUFACTURER} ${Build.MODEL}", Build.SUPPORTED_ABIS.toList(), Build.VERSION.SDK_INT, resources.displayMetrics.densityDpi),
            backgroundRun = AndroidBackgroundRun(this),
            backgroundUpdates = WorkBackgroundUpdates(this),
            managerInstaller = ApkManagerInstaller.forDevice(installer),
            reportShare = AndroidReportShare(this),
            crashLogs = RootCrashLogs(),
            mountedSettings = RootMountedSettings(),
            linkHandling = AndroidLinkHandling(this),
            helperApps = AndroidHelperApps(this, installer, screen),
            keyringIcon = AndroidKeyringIcon(this),
        )
        // Background work has no screen to set the language, and its notifications use it.
        applyLanguage(graph.settings.settings.value.language, resources.configuration)
        createNotificationChannels(this)
        created.countDown()
    }
}
