package app.reseam.manager.platform

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.lifecycleScope
import app.reseam.manager.ReseamApplication
import app.reseam.manager.data.Failure
import app.reseam.manager.resources.*
import app.reseam.manager.ui.components.Dialog
import app.reseam.manager.ui.components.DialogAction
import app.reseam.manager.ui.theme.ReseamTheme
import app.reseam.manager.ui.theme.reseamColors
import io.github.vinceglb.filekit.PlatformFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private const val AssetExtra = "asset"
private const val ShowDelayMillis = 600L
private const val DimAmount = 0.6f

/** Manager could not install the helper; a cancelled install is [Activity.RESULT_CANCELED]. */
private const val ResultFailed = Activity.RESULT_FIRST_USER

/**
 * Installs a helper app a patched app carries in its assets at [AssetExtra], so the patched app needs no permission to
 * install others. Any app can ask, and Shizuku installs without a prompt, so only helpers Reseam signed are installed.
 */
class HelperInstallActivity : ComponentActivity() {
    private val graph get() = (application as ReseamApplication).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val caller = callingPackage
        val asset = intent.getStringExtra(AssetExtra)
        // A recreated activity lost the install it was waiting for, so the app asks again.
        if (savedInstanceState != null || caller == null || asset == null) return finish()
        setContent { Installing() }
        lifecycleScope.launch {
            setResult(install(caller, asset))
            finish()
        }
    }

    /** Shows only when Android's prompt, which usually opens at once, isn't there. */
    @Composable
    private fun Installing() {
        val settings by graph.settings.settings.collectAsStateWithLifecycle()
        val state by lifecycle.currentStateAsState()
        var late by remember { mutableStateOf(false) }
        val shown = late && state.isAtLeast(Lifecycle.State.RESUMED)
        LaunchedEffect(Unit) {
            delay(ShowDelayMillis)
            late = true
        }
        LaunchedEffect(shown) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(if (shown) DimAmount else 0f)
        }
        if (!shown) return
        ReseamTheme(reseamColors(settings.theme.dark(isSystemInDarkTheme()), settings.dynamicColor)) {
            Dialog(
                headline = stringResource(Res.string.helper_installing),
                actions = listOf(DialogAction(stringResource(Res.string.cancel), ::finish)),
                onDismiss = ::finish,
            ) {
                CircularProgressIndicator()
            }
        }
    }

    private suspend fun install(caller: String, asset: String): Int =
        try {
            val outcome = withHelper(caller, asset) { helper ->
                installWhenAllowed { graph.artifactAction.run(PlatformFile(helper), graph.settings.settings.value.installer) }
            }
            when (outcome) {
                is ArtifactOutcome.Installed -> RESULT_OK
                ArtifactOutcome.TimedOut -> ResultFailed
                is ArtifactOutcome.Failed -> throw Failure.InstallFailed(outcome.reason, outcome.detail)
                else -> RESULT_CANCELED
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("ReseamManager", "Could not install the helper of $caller", error)
            ResultFailed
        }
}

/** Goes on by itself once the user is back from allowing Manager to install apps. */
private suspend fun HelperInstallActivity.installWhenAllowed(install: suspend () -> ArtifactOutcome): ArtifactOutcome {
    val outcome = install()
    if (outcome != ArtifactOutcome.PermissionRequested) return outcome
    lifecycle.currentStateFlow.first { !it.isAtLeast(Lifecycle.State.RESUMED) }
    lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
    return if (canInstallApps()) install() else outcome
}
