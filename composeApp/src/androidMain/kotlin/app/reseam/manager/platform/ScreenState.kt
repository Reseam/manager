package app.reseam.manager.platform

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether one of Manager's screens is in front, with nothing such as a system prompt over it. */
class ScreenState(application: Application) : Application.ActivityLifecycleCallbacks {
    private val inFrontState = MutableStateFlow(false)
    val inFront: StateFlow<Boolean> = inFrontState.asStateFlow()

    init {
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityResumed(activity: Activity) {
        inFrontState.value = true
    }

    override fun onActivityPaused(activity: Activity) {
        inFrontState.value = false
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
