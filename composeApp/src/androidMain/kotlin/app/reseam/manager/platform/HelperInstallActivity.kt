package app.reseam.manager.platform

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import app.reseam.manager.ReseamApplication
import app.reseam.manager.data.Failure
import io.github.vinceglb.filekit.PlatformFile
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val AssetExtra = "asset"

/** Manager could not install the helper; a cancelled install is [Activity.RESULT_CANCELED]. */
private const val ResultFailed = Activity.RESULT_FIRST_USER

/**
 * Installs a helper app a patched app carries in its assets at [AssetExtra], so the patched app needs no permission to
 * install others. Any app can ask, and Shizuku installs without a prompt, so only helpers Reseam signed are installed.
 */
class HelperInstallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val caller = callingPackage
        val asset = intent.getStringExtra(AssetExtra)
        // A recreated activity lost the install it was waiting for, so the app asks again.
        if (savedInstanceState != null || caller == null || asset == null) return finish()
        lifecycleScope.launch {
            setResult(install(caller, asset))
            finish()
        }
    }

    private suspend fun install(caller: String, asset: String): Int {
        val graph = (application as ReseamApplication).graph
        val helper = withContext(Dispatchers.IO) { File.createTempFile("helper", ".apk", sharedFolder()) }
        return try {
            withContext(Dispatchers.IO) {
                copyAsset(caller, asset, helper)
                // Checked on Manager's own copy, which the calling app can't change afterwards.
                check(isSignedByReseam(helper)) { "The helper is not signed by Reseam" }
            }
            when (val outcome = graph.artifactAction.run(PlatformFile(helper), graph.settings.settings.value.installer)) {
                is ArtifactOutcome.Installed -> RESULT_OK
                is ArtifactOutcome.Failed -> throw Failure.InstallFailed(outcome.reason, outcome.detail)
                else -> RESULT_CANCELED
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("ReseamManager", "Could not install the helper of $caller", error)
            ResultFailed
        } finally {
            helper.delete()
        }
    }
}

private fun Context.copyAsset(owner: String, asset: String, file: File) {
    packageManager.getResourcesForApplication(owner).assets.open(asset).use { input -> file.outputStream().use(input::copyTo) }
}

private fun Context.isSignedByReseam(apk: File): Boolean {
    val signers = packageManager.getPackageArchiveInfo(apk.path, SignerFlags)?.signers().orEmpty()
    return signers.isNotEmpty() && signers == packageManager.getPackageInfo(packageName, SignerFlags).signers()
}
