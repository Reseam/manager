package app.reseam.manager.data

import app.reseam.manager.platform.MountedSettings
import app.reseam.sdk.InstallMethod
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the user changed in a build's Reseam settings: each patch source's setting keys with their values. */
typealias ChangedSettings = Map<String, Map<String, String>>

@Serializable
data class BuildSettings(val build: PatchedAppKey, val changed: ChangedSettings)

@Serializable
data class AppSettingsLibrary(val builds: List<BuildSettings> = emptyList())

/** What a mounted build writes about its settings, see [MountedSettings]. */
@Serializable
private data class MountedReport(val settings: ChangedSettings)

class AppSettingsRepository(private val store: JsonStore<AppSettingsLibrary>, private val mounted: MountedSettings?) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Null while the build hasn't reported any, such as before its first start. */
    suspend fun of(build: PatchedAppKey): ChangedSettings? = when (build.installMethod) {
        InstallMethod.MOUNT -> mounted?.read(build.packageName)?.let { json.decodeFromString(MountedReport.serializer(), it).settings }
        else -> store.state.value.builds.firstOrNull { it.build == build }?.changed
    }

    suspend fun put(build: PatchedAppKey, changed: String) {
        val settings = BuildSettings(build, json.decodeFromString<ChangedSettings>(changed))
        store.update { library -> library.copy(builds = library.builds.filter { it.build != build } + settings) }
    }

    suspend fun retain(builds: Set<PatchedAppKey>) {
        if (store.state.value.builds.any { it.build !in builds }) store.update { library -> library.copy(builds = library.builds.filter { it.build in builds }) }
    }
}
