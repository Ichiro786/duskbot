package bot.dusk.nativeapp.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.net.URLDecoder

const val MOBILE_LINK_VERSION = 2
const val MOBILE_LOOKUP_SALT = "omb-mobile-v1"
const val DEFAULT_MOBILE_RELAY = "https://link.dusk.bot"

val WireJson = Json { classDiscriminator = "kind"; ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false; isLenient = true }

/** One way to reach a workspace (shared/mobile-link.ts MobileTransport). */
@Serializable
sealed interface Route {
    @Serializable @SerialName("https")
    data class Https(val url: String, val spki: String? = null) : Route

    @Serializable @SerialName("relay")
    data class Relay(val base: String, val channel: String, val token: String, val key: String) : Route

    @Serializable @SerialName("companion")
    data class Local(val url: String, val net: String, val priority: Int) : Route
}

@Serializable
data class Workspace(val name: String, val environmentId: String? = null, val kind: String)

@Serializable
data class Grant(val id: String, val secret: String, val expiresAt: Long, val issuedAt: Long? = null)

@Serializable
data class LinkPayload(val v: Int, val workspace: Workspace, val grant: Grant, val via: List<Route>)

sealed interface Scanned {
    data class Pair(val payload: LinkPayload) : Scanned
    data class Code(val code: String, val origin: String? = null) : Scanned
    data object Store : Scanned
    /** A desktop's "sign in a phone" link: the account's email and, when it carries one, the one-time phone code. */
    data class SignIn(val email: String, val code: String?, val preview: Boolean) : Scanned
}

object Links {
    private val B64URL = Regex("^[A-Za-z0-9_-]+$")
    private val RELAY_ID = Regex("^[a-z2-7]{10}$")
    private val COMPANION_KINDS = setOf("hosted", "tailnet", "lan", "bonjour")

    fun isStoreLink(input: String): Boolean {
        val value = input.trim()
        return Regex("^https://(apps\\.apple\\.com|play\\.google\\.com)/", RegexOption.IGNORE_CASE).containsMatchIn(value) ||
            Regex("^https://dusk\\.bot/download/?$", RegexOption.IGNORE_CASE).matches(value)
    }

    /** `https://dusk.bot/m/...` as the `duskbot://` link it stands for. */
    fun appLinkFromUniversal(link: String): String? {
        val url = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        if (url.scheme != "https" || url.host != "dusk.bot" || url.port != -1 || url.userInfo != null) return null
        val fragment = url.rawFragment.orEmpty()
        return when {
            url.path == "/m/open" -> "duskbot://open" + (url.rawQuery ?: fragment).let { if (it.isEmpty()) "" else "?$it" }
            url.path == "/m/pair" && fragment.isNotEmpty() && url.rawQuery == null -> "duskbot://pair?$fragment"
            url.path == "/m/signin" && url.rawQuery == null -> "duskbot://signin" + if (fragment.isEmpty()) "" else "?$fragment"
            else -> null
        }
    }

    private fun query(raw: String?): Map<String, String> = raw.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
        val at = it.indexOf('=')
        val key = if (at < 0) it else it.substring(0, at)
        val value = if (at < 0) "" else it.substring(at + 1)
        URLDecoder.decode(key, "UTF-8") to URLDecoder.decode(value, "UTF-8")
    }

    fun parseMobileLink(link: String): LinkPayload? {
        val url = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        if (url.scheme != "duskbot") return null
        val target = url.host ?: url.schemeSpecificPart.substringBefore('?').trimStart('/')
        if (target != "pair") return null
        val encoded = query(url.rawQuery ?: url.schemeSpecificPart.substringAfter('?', ""))["m"] ?: return null
        if (encoded.length > 8192 || !B64URL.matches(encoded)) return null
        return runCatching { parsePayload(WireJson.parseToJsonElement(String(Codec.unbase64(encoded)))) }.getOrNull()
    }

    private fun origin(value: String?, schemes: Set<String>): String? {
        val url = runCatching { URI(value ?: return null) }.getOrNull() ?: return null
        if (url.scheme !in schemes || url.host.isNullOrEmpty() || url.userInfo != null) return null
        if (!(url.rawPath.isNullOrEmpty() || url.rawPath == "/") || url.rawQuery != null || url.rawFragment != null) return null
        val default = if (url.scheme == "https") 443 else 80
        return "${url.scheme}://${url.host.lowercase()}${if (url.port == -1 || url.port == default) "" else ":${url.port}"}"
    }

    fun routes(list: JsonArray): List<Route> {
        val out = mutableListOf<Route>()
        val seen = mutableSetOf<String>()
        val companions = mutableListOf<Route.Local>()
        for (item in list) {
            val one = item as? JsonObject ?: continue
            fun str(key: String) = (one[key] as? JsonPrimitive)?.contentOrNull
            when (str("kind")) {
                "https" -> {
                    val url = origin(str("url"), setOf("https")) ?: continue
                    if (!seen.add(url)) continue
                    out += Route.Https(url, str("spki")?.takeIf { Regex("^[A-Za-z0-9+/]{43}=$").matches(it) })
                }
                "relay" -> {
                    val base = origin(str("base"), setOf("https", "http")) ?: continue
                    val channel = str("channel") ?: continue
                    val token = str("token") ?: continue
                    val key = str("key") ?: continue
                    if (!RELAY_ID.matches(channel) || !B64URL.matches(token) || token.length > 200 || !B64URL.matches(key) || key.length != 43) continue
                    out += Route.Relay(base, channel, token, key)
                }
                "companion" -> {
                    val net = str("net") ?: continue
                    val priority = (one["priority"] as? JsonPrimitive)?.intOrNull ?: continue
                    if (net !in COMPANION_KINDS || priority !in 0..1_000_000) continue
                    val url = companionOrigin(str("url"), net) ?: continue
                    if (companions.none { it.url == url }) companions += Route.Local(url, net, priority)
                }
            }
        }
        for (one in companions.sortedBy { it.priority }.take(8)) if (seen.add(one.url)) out += one
        return out.take(10)
    }

    /** shared/pairing-link.ts qrEndpoints: a hosted companion is https, every other kind plain http on the phone's own network. */
    private fun companionOrigin(value: String?, net: String): String? {
        val url = runCatching { URI(value ?: return null) }.getOrNull() ?: return null
        val host = url.host?.lowercase()?.removeSuffix(".") ?: return null
        if (url.scheme != (if (net == "hosted") "https" else "http") || url.userInfo != null) return null
        if (host.split('.').any { it.isEmpty() } || net == "tailnet" && !host.endsWith(".ts.net")) return null
        if (!(url.rawPath.isNullOrEmpty() || url.rawPath == "/") || url.rawQuery != null || url.rawFragment != null) return null
        val port = url.port
        if (port != -1 && port !in 1..65_535) return null
        val default = if (url.scheme == "https") 443 else 80
        return "${url.scheme}://$host${if (port == -1 || port == default) "" else ":$port"}"
    }

    fun parsePayload(value: JsonElement): LinkPayload? {
        val one = value as? JsonObject ?: return null
        if ((one["v"] as? JsonPrimitive)?.intOrNull != MOBILE_LINK_VERSION) return null
        val workspace = one["workspace"] as? JsonObject ?: return null
        val grant = one["grant"] as? JsonObject ?: return null
        val name = (workspace["name"] as? JsonPrimitive)?.contentOrNull ?: return null
        val kind = (workspace["kind"] as? JsonPrimitive)?.contentOrNull?.takeIf { it in setOf("vps", "mac", "server") } ?: return null
        val id = (grant["id"] as? JsonPrimitive)?.contentOrNull ?: return null
        val secret = (grant["secret"] as? JsonPrimitive)?.contentOrNull ?: return null
        val expiresAt = (grant["expiresAt"] as? JsonPrimitive)?.longOrNull ?: return null
        val issuedAt = (grant["issuedAt"] as? JsonPrimitive)?.longOrNull?.takeIf { it <= expiresAt }
        val via = routes(one["via"] as? JsonArray ?: return null)
        if (via.isEmpty()) return null
        return LinkPayload(
            v = MOBILE_LINK_VERSION,
            workspace = Workspace(name.take(80), (workspace["environmentId"] as? JsonPrimitive)?.contentOrNull, kind),
            grant = Grant(id, secret, expiresAt, issuedAt),
            via = via,
        )
    }

    /** What a scanned QR or typed text is (src/mobile/connection/pair.ts readScanned and parseTypedPairing). */
    /** `duskbot://signin?c=...&email=...&s=...` (shared/mobile-link.ts parseSignInLink). */
    fun signIn(link: String): Scanned.SignIn {
        val query = link.substringAfter('?', "").split('&').mapNotNull {
            val i = it.indexOf('='); if (i <= 0) null else it.substring(0, i) to java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()
        val email = query["email"].orEmpty().trim().takeIf { it.length <= 254 && Regex("^[^\\s@]+@[^\\s@]+$").matches(it) }.orEmpty()
        val code = query["c"]?.uppercase()?.takeIf { Regex("^[A-Z]{8}$").matches(it) }
        return Scanned.SignIn(email, code, query["s"] == "preview")
    }

    fun readScanned(input: String): Scanned? {
        if (isStoreLink(input)) return Scanned.Store
        val value = appLinkFromUniversal(input) ?: input.trim()
        if (value.startsWith("duskbot://signin")) return signIn(value)
        if (value.startsWith("duskbot:")) return parseMobileLink(value)?.let(Scanned::Pair)
        serverPairQr(value)?.let { return it }
        val code = value.replace(Regex("[-\\s]"), "").uppercase()
        if (Regex("^[A-Z0-9]{12}$").matches(code)) return Scanned.Code(code)
        val match = Regex("^(\\S+)\\s+([A-Za-z0-9]{12})$").find(value) ?: return null
        val host = match.groupValues[1]
        val origin = origin(if (host.contains("://")) host else "https://$host", setOf("https")) ?: return null
        return Scanned.Code(match.groupValues[2].uppercase(), origin)
    }

    private fun serverPairQr(value: String): Scanned.Code? {
        val url = runCatching { URI(value) }.getOrNull() ?: return null
        if (url.scheme != "https" || url.userInfo != null || url.path != "/pair" || url.rawQuery != null) return null
        val code = query(url.rawFragment)["code"]?.replace(Regex("[-\\s]"), "")?.uppercase() ?: return null
        if (!Regex("^[A-Z0-9]{12}$").matches(code)) return null
        return Scanned.Code(code, "https://${url.host}${if (url.port == -1) "" else ":${url.port}"}")
    }

    fun lookupId(code: String): String = Codec.hex(Codec.hkdf(code.toByteArray(), MOBILE_LOOKUP_SALT, "lookup", 16))

    fun lookupKey(code: String): ByteArray = Codec.hkdf(code.toByteArray(), MOBILE_LOOKUP_SALT, "seal", 32)

    fun openLookup(code: String, sealed: String): LinkPayload? {
        val id = lookupId(code)
        val plain = runCatching { Codec.unseal(lookupKey(code), id, sealed) }.getOrNull() ?: return null
        return runCatching { parsePayload(WireJson.parseToJsonElement(String(plain)).jsonObject) }.getOrNull()
    }

    /** `duskbot://open?...` notification and view targets. */
    fun parseOpenLink(link: String): Map<String, String>? {
        val value = appLinkFromUniversal(link) ?: link.trim()
        val url = runCatching { URI(value) }.getOrNull() ?: return null
        if (url.scheme != "duskbot" || (url.host ?: "") != "open") return null
        return query(url.rawQuery).filter { (key, v) -> key in setOf("env", "bot", "group", "thread", "message", "view") && Regex("^[A-Za-z0-9_.:-]{1,200}$").matches(v) }
    }
}
