package bot.dusk.nativeapp.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** How a provider is signed in from another device, as the workspace offers it. */
enum class SignIn { PasteCode, DeviceCode, OnComputer, None }

/**
 * One AI provider the workspace knows (`GET /api/instances`): whether it is ready, why not, and what can be done about it
 * from here. [installable]: the workspace can install it itself. [keyed]: it runs on an API key, which is added on the
 * computer.
 */
data class Provider(
    val id: String,
    val name: String,
    val driver: String,
    val ready: Boolean,
    val reason: String?,
    val version: String?,
    val signedIn: Boolean?,
    val keyed: Boolean,
    val installable: Boolean,
    val signIn: SignIn,
    val canSignOut: Boolean,
    val docsUrl: String?,
    val models: Int,
    val update: String?,
    val readOnly: Boolean,
) {
    /** Not installed, rather than installed and refusing: the workspace's own words for a missing program. */
    val missing: Boolean get() = !ready && reason != null && MISSING.containsMatchIn(reason)

    companion object {
        private val ID = Regex("^[\\w.-]{1,128}$")
        private val MISSING = Regex("CLI not found|isn't installed|not installed", RegexOption.IGNORE_CASE)

        fun valid(id: String) = ID.matches(id)

        fun from(o: JsonObject): Provider? {
            val id = o.str("instanceId")?.takeIf(::valid) ?: return null
            if (o.bool("unknownDriver") == true) return null
            val snapshot = o.obj("snapshot")
            val install = o.obj("install")
            val auth = o.obj("authentication")
            val managed = o["managed"] != null && o["managed"] !is kotlinx.serialization.json.JsonNull
            val method = auth?.str("method")
            return Provider(
                id = id,
                name = o.str("displayName")?.take(80) ?: id,
                driver = o.str("driverKind").orEmpty(),
                ready = snapshot?.str("state") == "available",
                reason = snapshot?.str("authenticationUnavailableReason") ?: snapshot?.str("reason"),
                version = snapshot?.str("version")?.take(60),
                signedIn = snapshot?.bool("authenticated"),
                keyed = o.str("access") == "api",
                installable = install?.obj("server") != null && !managed,
                signIn = when {
                    managed || o.bool("readOnly") == true -> SignIn.None
                    method == "paste-code" && o.str("driverKind") == "claudeAgent" -> SignIn.PasteCode
                    method == "device-code" -> SignIn.DeviceCode
                    method == "browser-pkce" || method == "browser" -> SignIn.OnComputer
                    else -> SignIn.None
                },
                canSignOut = auth?.bool("signOut") == true && !managed,
                docsUrl = install?.str("docsUrl")?.takeIf { it.startsWith("https://") },
                models = o.obj("models")?.arr("options")?.size ?: 0,
                update = snapshot?.obj("update")?.str("title"),
                readOnly = o.bool("readOnly") == true || managed,
            )
        }
    }
}

/** A sign-in under way: open [url] (and enter [userCode] there, for a device code), then come back. */
data class SignInFlow(val phase: String, val flowId: String?, val url: String?, val userCode: String?, val message: String?) {
    val waiting: Boolean get() = phase == "waiting"
    val done: Boolean get() = phase == "succeeded"

    companion object {
        fun from(o: JsonObject?): SignInFlow? {
            val auth = o?.obj("auth") ?: return null
            return SignInFlow(
                auth.str("phase") ?: return null,
                auth.str("flowId"),
                auth.str("authorizationUrl")?.takeIf { it.startsWith("https://") },
                auth.str("userCode")?.take(32),
                auth.str("message")?.take(300),
            )
        }
    }
}

/** How far an install has got: bytes of a known total while downloading, then setting up. */
data class InstallProgress(val settingUp: Boolean, val received: Long, val total: Long?)

suspend fun WorkspaceClient.providers(fresh: Boolean = false): List<Provider> =
    (request("GET", "/api/instances" + if (fresh) "?fresh=1" else "") as? JsonObject)?.arr("instances")
        ?.mapNotNull { (it as? JsonObject)?.let(Provider::from) }.orEmpty()

private fun path(id: String, action: String): String {
    require(Provider.valid(id))
    return "/api/instances/$id/$action"
}

/** A real one-line message through the provider: null when it has no way to check, else what went wrong or nothing. */
suspend fun WorkspaceClient.checkProvider(id: String): Result<Boolean?> = runCatching {
    val answer = request("POST", path(id, "check"), buildJsonObject {}, timeoutMs = 120_000) as? JsonObject
    when ((answer?.get("ok") as? JsonPrimitive)?.content) {
        "true" -> true
        "false" -> throw ProviderRefusal(answer?.str("error") ?: "It didn't answer.")
        else -> null
    }
}

suspend fun WorkspaceClient.refreshProviderModels(id: String) { request("POST", path(id, "refresh-models"), buildJsonObject {}, timeoutMs = 60_000) }

/** Holds until the install ends; the workspace keeps installing if this phone lets go, and [installProgress] tells how far. */
suspend fun WorkspaceClient.installProvider(id: String) { request("POST", path(id, "install"), buildJsonObject {}, timeoutMs = 15 * 60_000L) }

suspend fun WorkspaceClient.installProgress(id: String): Pair<Boolean, InstallProgress?> {
    val o = request("GET", path(id, "install")) as? JsonObject
    val p = o?.obj("progress")
    return (o?.bool("installing") == true) to p?.let { InstallProgress(it.str("phase") == "setup", it.long("received") ?: 0, it.long("total")) }
}

suspend fun WorkspaceClient.startSignIn(id: String): SignInFlow? =
    SignInFlow.from(request("POST", path(id, "auth/start"), buildJsonObject { put("browser", false) }, timeoutMs = 60_000) as? JsonObject)

suspend fun WorkspaceClient.signInStatus(id: String, flowId: String): SignInFlow? =
    SignInFlow.from(request("GET", path(id, "auth/status") + "?flowId=" + java.net.URLEncoder.encode(flowId, "UTF-8")) as? JsonObject)

/** The code the provider's page showed after signing in, pasted back. Security: sent only to the workspace that started the flow. */
suspend fun WorkspaceClient.finishSignIn(id: String, flowId: String, code: String) {
    request("POST", path(id, "auth/complete"), buildJsonObject { put("flowId", flowId); put("code", code.trim()) }, timeoutMs = 60_000)
}

suspend fun WorkspaceClient.cancelSignIn(id: String, flowId: String) {
    request("POST", path(id, "auth/cancel"), buildJsonObject { put("flowId", flowId) })
}

suspend fun WorkspaceClient.signOutProvider(id: String) { request("POST", path(id, "auth/sign-out"), buildJsonObject {}) }

/** The workspace's own explanation of why a check failed. */
class ProviderRefusal(override val message: String) : Exception(message)
