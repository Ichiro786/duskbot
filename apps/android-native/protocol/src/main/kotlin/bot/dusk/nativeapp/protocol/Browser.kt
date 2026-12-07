package bot.dusk.nativeapp.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.Base64

/**
 * Who drives a bot's browser. [You] only while this phone holds it: a `together` view of the person's own browser reads
 * `owned` and `controlling` with nobody holding it (server/browser/viewers/core.ts controlFor), and that is [Unclaimed].
 * [Agent] is a hold of this person's that waits for the bot's current step.
 */
enum class Controller { You, Agent, AnotherViewer, Unclaimed }

data class BrowserTab(val id: String, val title: String, val url: String, val active: Boolean)

data class BrowserDialog(val type: String, val message: String, val defaultValue: String)

/** One event of `GET /api/bots/:id/browser/live` (server/browser/viewers/live-v1.ts). */
sealed interface LiveEvent {
    data object Waiting : LiveEvent
    data class Ready(val viewerId: String, val inputBatch: Int) : LiveEvent
    data object Heartbeat : LiveEvent
    class Frame(val jpeg: ByteArray, val seq: Long, val deviceWidth: Int?, val deviceHeight: Int?) : LiveEvent
    data class Tabs(val tabs: List<BrowserTab>) : LiveEvent
    data class Url(val url: String) : LiveEvent
    data class Clipboard(val text: String) : LiveEvent
    data class Viewport(val width: Int, val height: Int) : LiveEvent
    data class Control(val controller: Controller, val owned: Boolean, val dialog: BrowserDialog?) : LiveEvent
    data class Failed(val retryable: Boolean, val message: String?, val asleep: Boolean) : LiveEvent

    companion object {
        fun parse(name: String, data: String): LiveEvent? {
            val o = runCatching { WireJson.parseToJsonElement(data).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
            return when (name) {
                "waiting" -> Waiting
                "ready" -> o.str("viewerId")?.takeIf { it.isNotEmpty() }?.let { Ready(it, (o.long("inputBatch") ?: 1).toInt().coerceIn(1, 64)) }
                "heartbeat" -> Heartbeat
                "frame" -> {
                    val encoded = o.str("data") ?: return null
                    val seq = o.long("seq") ?: return null
                    val bytes = runCatching { Base64.getDecoder().decode(encoded) }.getOrNull() ?: return null
                    val meta = o.obj("metadata")
                    Frame(bytes, seq, meta?.long("deviceWidth")?.toInt(), meta?.long("deviceHeight")?.toInt())
                }
                "tabs" -> o.arr("tabs")?.let { list ->
                    Tabs(list.mapNotNull { (it as? JsonObject)?.let { t -> t.str("tabId")?.let { id -> BrowserTab(id, t.str("title").orEmpty(), t.str("url").orEmpty(), t.bool("active") == true) } } })
                }
                "url" -> o.str("url")?.let(::Url)
                "clipboard" -> o.str("text")?.let(::Clipboard)
                "status" -> {
                    val w = o.long("viewportWidth") ?: 0; val h = o.long("viewportHeight") ?: 0
                    if (w > 0 && h > 0) Viewport(w.toInt(), h.toInt()) else null
                }
                "control" -> {
                    val owned = o.bool("owned") == true
                    val held = o.bool("held") == true
                    val controller = when {
                        held && owned && o.bool("controlling") == true -> Controller.You
                        held && owned -> Controller.Agent
                        held -> Controller.AnotherViewer
                        else -> Controller.Unclaimed
                    }
                    val d = o.obj("dialog")
                    val dialog = if (d != null) {
                        val type = d.str("type"); val message = d.str("message"); val value = d.str("defaultValue")
                        if (type != null && message != null && value != null) BrowserDialog(type, message, value) else null
                    } else null
                    Control(controller, owned, dialog)
                }
                "error" -> Failed(o.bool("retryable") == true, o.str("message"), o.bool("asleep") == true)
                else -> null
            }
        }
    }
}

/** What the person does on the live view, as the v1 action bodies (src/lib/browser-stream-v1.ts liveAction). */
object BrowserInput {
    const val CHAR_LIMIT = 4_096
    const val BATCH_BYTES = 24_000

    private fun clamp(v: Float) = v.coerceIn(0f, 8_192f).toDouble()

    fun mouse(event: String, x: Float, y: Float, clicks: Int = 1, button: String = "left"): JsonObject = buildJsonObject {
        put("type", "input_mouse"); put("eventType", event); put("x", clamp(x)); put("y", clamp(y))
        put("button", if (event == "mouseMoved") "none" else button); put("clickCount", clicks); put("modifiers", 0)
    }

    /** A move with the left button held, which the page sees as a drag. */
    fun drag(x: Float, y: Float): JsonObject = buildJsonObject {
        put("type", "input_mouse"); put("eventType", "mouseMoved"); put("x", clamp(x)); put("y", clamp(y))
        put("button", "left"); put("clickCount", 0); put("modifiers", 0)
    }

    fun wheel(x: Float, y: Float, dx: Float, dy: Float): JsonObject = buildJsonObject {
        put("type", "input_mouse"); put("eventType", "mouseWheel"); put("x", clamp(x)); put("y", clamp(y))
        put("button", "none"); put("deltaX", dx.coerceIn(-10_000f, 10_000f).toDouble()); put("deltaY", dy.coerceIn(-10_000f, 10_000f).toDouble()); put("modifiers", 0)
    }

    /** Keys the phone keyboard sends as keys, not text: DOM `key`, `code` and the Windows virtual key code. */
    enum class Key(val key: String, val code: String, val vk: Int, val text: String? = null) {
        Backspace("Backspace", "Backspace", 8), Tab("Tab", "Tab", 9), Enter("Enter", "Enter", 13, "\r"), Escape("Escape", "Escape", 27),
        End("End", "End", 35), Home("Home", "Home", 36), Left("ArrowLeft", "ArrowLeft", 37), Up("ArrowUp", "ArrowUp", 38),
        Right("ArrowRight", "ArrowRight", 39), Down("ArrowDown", "ArrowDown", 40), Delete("Delete", "Delete", 46),
    }

    fun key(key: Key): List<JsonObject> = listOf("keyDown", "keyUp").map { type ->
        buildJsonObject {
            put("type", "input_keyboard"); put("eventType", type); put("key", key.key); put("code", key.code)
            put("windowsVirtualKeyCode", key.vk); put("modifiers", 0)
            if (type == "keyDown" && key.text != null) put("text", key.text)
        }
    }

    fun text(text: String): List<JsonObject> = text.chunked(CHAR_LIMIT).map { chunk ->
        buildJsonObject { put("type", "input_keyboard"); put("eventType", "char"); put("text", chunk) }
    }

    fun simple(type: String): JsonObject = buildJsonObject { put("type", type) }
    fun navigate(url: String): JsonObject = buildJsonObject { put("type", "navigate"); put("url", url) }
    fun tab(type: String, tabId: String): JsonObject = buildJsonObject { put("type", type); put("tabId", tabId) }
    fun newTab(url: String): JsonObject = buildJsonObject { put("type", "tab-new"); put("url", url) }
    fun resize(width: Int, height: Int): JsonObject = buildJsonObject { put("type", "resize"); put("width", width); put("height", height) }
    fun dialog(accept: Boolean, promptText: String?): JsonObject = buildJsonObject {
        put("type", "dialog"); put("accept", accept); if (promptText != null) put("promptText", promptText.take(CHAR_LIMIT))
    }

    /** A one-line account of a request for a debug log. Security: it names keys and counts typed characters but never carries what was typed. */
    fun describe(request: JsonElement): String {
        val o = request as? JsonObject ?: return "?"
        return when (o.str("type")) {
            "input_batch" -> (o["events"] as? JsonArray).orEmpty().let { events -> "batch of ${events.size}: " + events.joinToString(", ") { describe(it) } }
            "input_keyboard" -> if (o.str("eventType") == "char") "text of ${o.str("text").orEmpty().length}" else "${o.str("eventType")} ${o.str("key")}"
            "input_mouse" -> "${o.str("eventType")} at ${o.str("x")?.toDoubleOrNull()?.toInt()},${o.str("y")?.toDoubleOrNull()?.toInt()}"
            else -> o.str("type") ?: "?"
        }
    }

    private fun movement(o: JsonObject) = o.str("type") == "input_mouse" && (o.str("eventType") == "mouseMoved" || o.str("eventType") == "mouseWheel")
    fun batchable(o: JsonObject) = o.str("type") == "input_mouse" || o.str("type") == "input_keyboard"

    /** A newer move replaces a queued one of the same kind, so a drag never lags behind a slow link. */
    fun coalesce(queue: MutableList<JsonObject>, next: JsonObject) {
        val last = queue.lastOrNull()
        if (last != null && movement(next) && movement(last) && last.str("eventType") == next.str("eventType") && last.str("button") == next.str("button")) {
            queue[queue.lastIndex] = if (next.str("eventType") == "mouseWheel") buildJsonObject {
                next.forEach { (k, v) -> put(k, v) }
                put("deltaX", (last.dbl("deltaX") + next.dbl("deltaX")).coerceIn(-10_000.0, 10_000.0))
                put("deltaY", (last.dbl("deltaY") + next.dbl("deltaY")).coerceIn(-10_000.0, 10_000.0))
            } else next
        } else queue.add(next)
    }

    /** The next request from the queue: one action, or as many leading inputs as one batch may carry. */
    fun take(queue: MutableList<JsonObject>, limit: Int): JsonElement? {
        val first = queue.firstOrNull() ?: return null
        if (limit <= 1 || !batchable(first)) return queue.removeAt(0)
        val taken = mutableListOf<JsonObject>()
        var bytes = 40
        while (taken.size < limit && queue.isNotEmpty() && batchable(queue[0])) {
            val size = queue[0].toString().length + 1
            if (taken.isNotEmpty() && bytes + size > BATCH_BYTES) break
            bytes += size
            taken.add(queue.removeAt(0))
        }
        return if (taken.size == 1) taken[0] else buildJsonObject { put("type", "input_batch"); put("events", JsonArray(taken)) }
    }

    private fun JsonObject.dbl(key: String) = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
}

/** What changed between two states of the typing field: keys to erase, then text to type; [restart] when the field should start over. */
data class TypedEdit(val erased: Int, val typed: String, val restart: Boolean)

/**
 * The field keeps what the keyboard composes, so the keyboard can revise a word, and only the difference is sent to the
 * page. Its leading [sentinel] lets a delete on an empty field still arrive; deleting it erases one key on the page.
 */
fun typedEdit(before: String, after: String, sentinel: String): TypedEdit {
    if (after == before) return TypedEdit(0, "", false)
    if (!after.startsWith(sentinel)) return TypedEdit((before.length - after.length).coerceAtLeast(1), "", true)
    val same = before.commonPrefixWith(after).length.coerceAtLeast(sentinel.length)
    val typed = after.substring(same)
    return TypedEdit(before.length - same, typed, '\n' in typed)
}

/** The JPEG's own size, read from its start-of-frame marker; null for anything else. */
fun jpegSize(bytes: ByteArray): Pair<Int, Int>? {
    if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return null
    var i = 2
    while (i + 9 < bytes.size) {
        if (bytes[i] != 0xFF.toByte()) { i++; continue }
        val marker = bytes[i + 1].toInt() and 0xFF
        val length = ((bytes[i + 2].toInt() and 0xFF) shl 8) or (bytes[i + 3].toInt() and 0xFF)
        if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
            val h = ((bytes[i + 5].toInt() and 0xFF) shl 8) or (bytes[i + 6].toInt() and 0xFF)
            val w = ((bytes[i + 7].toInt() and 0xFF) shl 8) or (bytes[i + 8].toInt() and 0xFF)
            return w to h
        }
        i += 2 + length
    }
    return null
}

/** Seconds between reconnects after the live view drops, as the web client waits; after the last one it stops. */
val LIVE_RETRY_SECONDS = listOf(1, 2, 4, 8, 15)

/** The page a browser that shows nothing yet opens on (src/components/bot-panel/LocalBrowser.tsx START_PAGE). */
const val START_PAGE = "https://www.google.com/"

/** A tab with nothing on it yet (src/lib/local-browser.ts blankPage). */
fun blankPage(url: String): Boolean {
    val bare = url.trim().lowercase()
    return bare.isEmpty() || bare == "about:blank" || bare.startsWith("chrome://newtab") || bare.startsWith("chrome://new-tab-page") || bare.startsWith("chrome-search://")
}

/** What a typed address opens: a web address as it is, a bare name as https, anything else as a search. */
fun addressTarget(typed: String): String? {
    val text = typed.trim()
    if (text.isEmpty()) return null
    if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(text)) return text
    val looksLikeHost = !text.contains(' ') && (text.contains('.') || text.startsWith("localhost")) && !text.endsWith('.')
    return if (looksLikeHost) "https://$text" else "https://www.google.com/search?q=" + java.net.URLEncoder.encode(text, "UTF-8")
}
