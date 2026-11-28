package app.reseam.manager.ui.nav

import androidx.navigation3.runtime.NavKey
import androidx.savedstate.serialization.SavedStateConfiguration
import app.reseam.manager.data.AppSource
import app.reseam.manager.data.Fit
import app.reseam.manager.data.PatchedAppKey
import app.reseam.manager.sdk.SelectionSerializer
import app.reseam.sdk.PatchSelection
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass

@Serializable
sealed interface Route : NavKey {
    @Serializable data object Home : Route

    @Serializable data class App(val packageName: String, val picked: AppSource? = null) : Route

    @Serializable data class Patches(val packageName: String) : Route

    @Serializable
    data class Run(
        val packageName: String,
        val source: AppSource,
        @Serializable(with = SelectionSerializer::class) val selection: PatchSelection,
        /** The listed patches the run takes, as `<bundle>/<id>`, which its progress counts. */
        val patches: List<String>,
        val mount: Boolean,
        val fit: Fit,
        val unusedBundles: Set<String>,
        val startedAtEpochMs: Long,
    ) : Route

    @Serializable data class Crashes(val build: PatchedAppKey) : Route

    @Serializable data class Crash(val id: String) : Route

    @Serializable data object Settings : Route

    @Serializable data object Sources : Route

    @Serializable data class Source(val id: String) : Route

    /** The patch source being added, from a link, a file or the community list, until it's added or left. */
    @Serializable data object SourceReview : Route

    @Serializable data class Patch(val bundleId: String, val patchId: String) : Route

    @Serializable data object SigningKey : Route

    @Serializable data object SavedApks : Route

    @Serializable data object Licenses : Route

    @Serializable data object Updates : Route

    @Serializable data class Announcement(val id: Long) : Route

    @Serializable data class WhatsNew(val bundleId: String) : Route

    @Serializable data class Releases(val bundleId: String) : Route

    /** One release of the official patches, or of Reseam Manager when [bundleId] is null. */
    @Serializable data class Release(val bundleId: String?, val version: String) : Route
}

val Route.packageName: String?
    get() = when (this) {
        is Route.App -> packageName
        is Route.Patches -> packageName
        else -> null
    }

/** Every route, so the back stack outlives the process. */
internal val NavState = SavedStateConfiguration {
    serializersModule = SerializersModule {
        polymorphic(NavKey::class) {
            subclass(Route.Home::class)
            subclass(Route.App::class)
            subclass(Route.Patches::class)
            subclass(Route.Run::class)
            subclass(Route.Crashes::class)
            subclass(Route.Crash::class)
            subclass(Route.Settings::class)
            subclass(Route.Sources::class)
            subclass(Route.Source::class)
            subclass(Route.SourceReview::class)
            subclass(Route.Patch::class)
            subclass(Route.SigningKey::class)
            subclass(Route.SavedApks::class)
            subclass(Route.Licenses::class)
            subclass(Route.Updates::class)
            subclass(Route.Announcement::class)
            subclass(Route.WhatsNew::class)
            subclass(Route.Releases::class)
            subclass(Route.Release::class)
        }
    }
}
