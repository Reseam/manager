package app.reseam.manager.data

import app.reseam.manager.platform.DeviceProfile
import app.reseam.manager.platform.HttpStatusException
import app.reseam.manager.platform.SourceSession
import app.reseam.manager.platform.Transfer
import app.reseam.manager.platform.httpDownload
import app.reseam.manager.platform.httpGetText
import app.reseam.manager.platform.httpPostText
import app.reseam.manager.platform.httpText
import io.github.vinceglb.filekit.PlatformFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

const val DefaultDownloaderBaseUrl = "https://dl.reseam.app/v1"

/** Stands for whichever site the service answers from unless asked another. */
const val DefaultSource = "default"

/** The most apps the service names in one question. */
private const val MaxAppsPerQuestion = 100

/** The kind of file a build downloads as, which is also its [extension]. */
@Serializable
enum class BuildFormat(val extension: String) {
    @SerialName("apk")
    Apk("apk"),

    @SerialName("apkm")
    Apkm("apkm"),

    @SerialName("apks")
    Apks("apks"),

    @SerialName("xapk")
    Xapk("xapk"),
}

/** [sdk] is the lowest API level it installs on, and [android] the release it stands for, such as `8.1`. */
@Serializable
data class Build(
    val id: String,
    val versionName: String,
    val format: BuildFormat,
    val sdk: Int? = null,
    val android: String? = null,
) {
    /** Whether it installs on [device]'s Android; anything does without a device. */
    fun runsOn(device: DeviceProfile?): Boolean = device == null || (sdk ?: 0) <= device.sdk
}

@Serializable
data class SourceApp(val name: String)

@Serializable
data class ListedVersion(val version: String)

@Serializable
data class VersionPage(val versions: List<ListedVersion>, val pages: Int)

/** [best] is the build the service chose, or null when none suits the device. */
@Serializable
data class AppBuilds(val app: SourceApp, val builds: List<Build>, val best: String? = null) {
    val chosen: Build? get() = best?.let { id -> builds.first { it.id == id } }
}

@Serializable
private data class DeviceQuery(val abis: List<String>, val sdk: Int, val densityDpi: Int)

/** The icon loads without a session. */
@Serializable
data class AppInfo(val name: String, val icon: String? = null)

@Serializable
private data class AppInfos(val apps: Map<String, AppInfo>)

@Serializable
data class DownloadTarget(val url: String, val headers: Map<String, String>)

@Serializable
private data class Query(
    val source: String,
    val op: String,
    @SerialName("package") val packageName: String? = null,
    val packages: List<String>? = null,
    val version: String? = null,
    val build: String? = null,
    val fit: Fit? = null,
    val device: DeviceQuery? = null,
)

@Serializable
private data class Ask(val ticket: String, val responses: List<Page>? = null, val passed: PassedCheck? = null)

@Serializable
private data class Request(
    val id: String,
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

@Serializable
private data class Page(val id: String, val status: Int, val body: String)

@Serializable
private sealed interface Reply {
    @Serializable
    @SerialName("ok")
    data class Ok(val data: JsonElement) : Reply

    @Serializable
    @SerialName("fetch")
    data class Fetch(val ticket: String, val requests: List<Request>) : Reply

    @Serializable
    @SerialName("check")
    data class Check(val ticket: String, val check: HoldCheck) : Reply
}

@Serializable
private data class ServiceError(val error: String)

private val ProtocolJson = Json {
    ignoreUnknownKeys = true
    classDiscriminator = "status"
    explicitNulls = false
}

private val JsonHeaders = mapOf("Content-Type" to "application/json")

class Downloader(private val baseUrl: String, private val session: SourceSession, private val checks: HoldChecks) {
    private var sites: List<DownloadSite>? = null

    /** The sites users choose from, which stay the same while Manager runs. */
    suspend fun sites(): List<DownloadSite> = sites ?: ProtocolJson.decodeFromString<List<DownloadSite>>(httpGetText("$baseUrl/sources")).also { sites = it }

    /** Questions stay sequential: bursts get the client challenged for a long while. */
    private val lock = Mutex()

    /**
     * The builds of [version], the newest when null, with the one [fit] picks for [device]; without a device, for any
     * phone. Without a [site], from the service's default.
     */
    suspend fun builds(packageName: String, version: String?, fit: Fit, device: DeviceProfile?, site: String? = null): AppBuilds {
        val query = device?.let { DeviceQuery(it.abis, it.sdk, it.densityDpi) }
        val question = Query(site ?: DefaultSource, "builds", packageName = packageName, version = version, fit = if (query == null) Fit.Any else fit, device = query)
        return ask(question, AppBuilds.serializer())
    }

    /** The newest versions [site] lists of the app. */
    suspend fun versions(packageName: String, site: String): VersionPage =
        ask(Query(site, "versions", packageName = packageName), VersionPage.serializer())

    /** Apps nobody could name are left out. */
    suspend fun apps(packageNames: List<String>): Map<String, AppInfo> = packageNames.chunked(MaxAppsPerQuestion)
        .flatMap { chunk -> ask(Query(DefaultSource, "apps", packages = chunk), AppInfos.serializer()).apps.entries }
        .associate { it.key to it.value }

    suspend fun resolve(build: Build, site: String?): DownloadTarget =
        ask(Query(site ?: DefaultSource, "resolve", build = build.id), DownloadTarget.serializer())

    suspend fun download(target: DownloadTarget, into: PlatformFile, onProgress: (Transfer) -> Unit) = challengeable(target.url) {
        httpDownload(target.url, into, sourceHeaders(target.url) + target.headers, onProgress)
    }

    private suspend fun <T> ask(query: Query, serializer: DeserializationStrategy<T>): T = lock.withLock {
        withContext(Dispatchers.IO) {
            var reply = post("$baseUrl/query", ProtocolJson.encodeToString(query))
            while (reply !is Reply.Ok) {
                val answer = when (reply) {
                    is Reply.Fetch -> Ask(reply.ticket, responses = reply.requests.map { fetch(it) })
                    is Reply.Check -> Ask(reply.ticket, passed = checks.pass(reply.check))
                }
                reply = post("$baseUrl/continue", ProtocolJson.encodeToString(answer))
            }
            ProtocolJson.decodeFromJsonElement(serializer, reply.data)
        }
    }

    private suspend fun post(url: String, body: String): Reply = try {
        ProtocolJson.decodeFromString(httpPostText(url, body, JsonHeaders))
    } catch (refused: HttpStatusException) {
        val message = refused.serviceMessage() ?: throw refused
        // The service answers 404 for what a site doesn't have.
        throw if (refused.status == 404) Failure.DownloadUnavailable(message) else Failure.DownloadRefused(message)
    }

    private suspend fun fetch(request: Request): Page {
        val headers = sourceHeaders(request.url) + request.headers
        val body = if (request.method == "POST") request.body.orEmpty() else null
        val page = challengeable(request.url) { httpText(request.url, headers, body) }
        return Page(request.id, page.status, page.body)
    }

    /** The source's bot check refuses [url] until the user passes it in a browser. */
    private suspend fun <T> challengeable(url: String, request: suspend () -> T): T = try {
        request()
    } catch (refused: HttpStatusException) {
        if (refused.header("cf-mitigated") == "challenge") throw Failure.HumanCheckRequired(url)
        throw refused
    }

    private fun sourceHeaders(url: String): Map<String, String> = buildMap {
        put("User-Agent", session.userAgent)
        session.cookies(url)?.let { put("Cookie", it) }
    }
}

private fun HttpStatusException.serviceMessage(): String? =
    runCatching { ProtocolJson.decodeFromString<ServiceError>(body).error }.getOrNull()
