package bot.dusk.nativeapp.protocol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.util.UUID

/** [event]: the `event:` field, "message" when the stream names none. */
data class SseEvent(val id: String?, val data: String, val event: String = "message")

object Sse {
    /** text/event-stream (WHATWG HTML 9.2.6): fields per line, a blank line ends the event, `:` lines are comments. */
    fun events(lines: Sequence<String>): Sequence<SseEvent> = sequence {
        var id: String? = null
        var name = "message"
        val data = StringBuilder()
        var any = false
        for (raw in lines) {
            val line = raw.removeSuffix("\r")
            if (line.isEmpty()) {
                if (any) yield(SseEvent(id, data.toString(), name))
                data.clear(); any = false; name = "message"
                continue
            }
            if (line.startsWith(":")) continue
            val colon = line.indexOf(':')
            val field = if (colon < 0) line else line.substring(0, colon)
            var value = if (colon < 0) "" else line.substring(colon + 1)
            if (value.startsWith(" ")) value = value.substring(1)
            when (field) {
                "data" -> { if (any) data.append('\n'); data.append(value); any = true }
                "id" -> if ('\u0000' !in value) id = value
                "event" -> name = value.ifEmpty { "message" }
            }
        }
        if (any) yield(SseEvent(id, data.toString(), name))
    }
}

data class RelayGrant(val base: String, val channel: String, val agentPub: String)

/** [relayLost]: the workspace has a relay but no longer a channel for this phone. */
data class RoutesAnswer(val direct: List<Route>, val relay: RelayGrant?, val relayLost: Boolean)

data class Uploaded(val path: String, val name: String, val bytes: Long, val mime: String?, val image: Boolean)

data class OlderPage(val messages: List<Message>, val hasMore: Boolean)

data class Routine(val id: String, val name: String, val botId: String, val enabled: Boolean, val prompt: String, val raw: JsonObject) {
    companion object {
        fun from(o: JsonObject): Routine? = o.str("id")?.let { id -> Routine(id, o.str("name").orEmpty(), o.str("botId").orEmpty(), o.bool("enabled") == true, o.str("prompt").orEmpty(), o) }
    }
}

data class Device(val id: String, val name: String, val platform: String, val lastSeenAt: Long?, val current: Boolean, val raw: JsonObject) {
    companion object {
        fun from(o: JsonObject): Device? = o.str("id")?.let { id -> Device(
            id, o.str("name").orEmpty(), o.str("platform").orEmpty(),
            o.long("lastSeenAt") ?: o.long("lastUsedAt"), o.bool("current") == true, o,
        ) }
    }
}

sealed interface CardReply {
    data class Choose(val option: String) : CardReply
    data class Answer(val text: String) : CardReply
    data object Dismiss : CardReply
}

/** The workspace's HTTP API (server/routes) over whichever route the phone reached it by. */
class WorkspaceClient(val transport: Transport) {
    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    suspend fun request(method: String, path: String, body: JsonElement? = null, timeoutMs: Long = 20_000): JsonElement? = withContext(Dispatchers.IO) {
        val headers = if (body != null) mapOf("Content-Type" to "application/json") else emptyMap()
        transport.call(method, path, headers, body?.toString()?.toByteArray(), timeoutMs = timeoutMs).use { reply ->
            if (!reply.ok) throw reply.refusal()
            reply.json()
        }
    }

    private suspend fun obj(method: String, path: String, body: JsonElement? = null): JsonObject =
        request(method, path, body) as? JsonObject ?: JsonObject(emptyMap())

    suspend fun snapshot(messages: Int = 40): Snapshot = Snapshot.from(obj("GET", "/api/bots?messages=$messages"))

    /**
     * Someone is using the home now: through a Cloud's edge this credentialed POST is what
     * starts a sleeping machine, held until the home answers; anywhere else it changes nothing.
     */
    suspend fun wake(intent: String = "click") {
        request("POST", "/api/cloud/wake", buildJsonObject { put("intent", intent) }, timeoutMs = CloudWake.HOLD_MS)
    }

    /** `/api/events` until the stream ends or the caller cancels; the last `id:` resumes the next one. */
    fun events(since: String?): Flow<Pair<String?, Frame>> = flow {
        val path = "/api/events" + if (since != null) "?since=${enc(since)}" else ""
        val reply = transport.call("GET", path, mapOf("Accept" to "text/event-stream"), stream = true)
        val unblock = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { reply.close() }
        try {
            if (!reply.ok) throw reply.refusal()
            val lines = reply.body.bufferedReader().lineSequence()
            for (event in Sse.events(lines)) {
                if (!currentCoroutineContext().isActive) break
                val o = runCatching { WireJson.parseToJsonElement(event.data).jsonObject }.getOrNull() ?: continue
                val frame = Frame.parse(o) ?: continue
                emit(event.id to frame)
            }
        } finally {
            unblock?.dispose()
            reply.close()
        }
    }.flowOn(Dispatchers.IO)

    private fun owner(botId: String?, roomId: String?) = if (roomId != null) "/api/groups/$roomId" else "/api/bots/$botId"

    suspend fun send(botId: String?, roomId: String?, threadId: String, text: String, replyToId: String? = null, mentions: List<String> = emptyList(), sendId: String = UUID.randomUUID().toString()): JsonObject =
        obj("POST", owner(botId, roomId) + "/messages", buildJsonObject {
            put("text", text); put("threadId", threadId); put("sendId", sendId)
            if (replyToId != null) put("replyToId", replyToId)
            if (mentions.isNotEmpty()) put("mentions", buildJsonArray { mentions.forEach { add(JsonPrimitive(it)) } })
        })

    suspend fun interrupt(botId: String?, roomId: String?, threadId: String) {
        request("POST", owner(botId, roomId) + "/interrupt", buildJsonObject { put("threadId", threadId) })
    }

    suspend fun markRead(botId: String?, roomId: String?, threadId: String) {
        request("POST", owner(botId, roomId) + "/read", buildJsonObject { put("threadId", threadId) })
    }

    suspend fun edit(botId: String, threadId: String, messageId: String, text: String) {
        request("POST", "/api/bots/$botId/messages/${enc(messageId)}/edit", buildJsonObject {
            put("text", text); put("threadId", threadId); put("sendId", UUID.randomUUID().toString())
        })
    }

    suspend fun truncate(botId: String, threadId: String, messageId: String) {
        request("POST", "/api/bots/$botId/messages/${enc(messageId)}/truncate", buildJsonObject { put("threadId", threadId) })
    }

    /** src/lib/card-answer.ts: a card holding a request answers the engine; one without is marked answered and its reply sent as a message. */
    /** `on`: true adds, false removes; the server answers how it reached the bot (shared/reactions.ts ReactionDelivery). */
    suspend fun react(threadId: String, messageId: String, emoji: String, on: Boolean): String? =
        (request("POST", "/api/threads/${enc(threadId)}/messages/${enc(messageId)}/reactions", buildJsonObject { put("emoji", emoji); put("on", on) }) as? JsonObject)?.str("delivery")

    /** A null [messageId] unpins. A bot pins on its conversation, a room on itself. */
    suspend fun pinMessage(botId: String?, roomId: String?, threadId: String, messageId: String?) {
        val body = buildJsonObject { put("pinnedMessageId", messageId.orEmpty()) }
        if (roomId != null) request("PATCH", "/api/groups/${enc(roomId)}", body)
        else request("PATCH", "/api/bots/$botId/tasks/${enc(threadId)}", body)
    }

    /** Puts [botIds] in this order for every client; the fleet's other bots keep their places. */
    suspend fun orderBots(botIds: List<String>) {
        request("PUT", "/api/bots/order", buildJsonObject { put("botIds", buildJsonArray { botIds.forEach { add(JsonPrimitive(it)) } }) })
    }

    /** A new room of [memberIds], set up at once with who answers and an optional brief every member reads. */
    suspend fun createRoom(name: String, memberIds: List<String>, responder: Responder, bulletin: String = ""): Room? =
        obj("POST", "/api/groups", buildJsonObject {
            if (name.isNotBlank()) put("name", name.trim())
            put("memberIds", buildJsonArray { memberIds.forEach { add(JsonPrimitive(it)) } })
            put("setup", buildJsonObject { put("bulletin", bulletin); put("defaultResponder", responder.toJson()) })
        }).obj("group")?.let { Room.from(it) }

    /** Changes a room's name, members or who answers; null leaves that as it is. */
    suspend fun patchRoom(roomId: String, name: String? = null, memberIds: List<String>? = null, responder: Responder? = null): Room? =
        (request("PATCH", "/api/groups/${enc(roomId)}", buildJsonObject {
            if (name != null) put("name", name)
            if (memberIds != null) put("memberIds", buildJsonArray { memberIds.forEach { add(JsonPrimitive(it)) } })
            if (responder != null) put("defaultResponder", responder.toJson())
        }) as? JsonObject)?.obj("group")?.let { Room.from(it) }

    suspend fun instances(): List<Instance> =
        obj("GET", "/api/instances").arr("instances")?.mapNotNull { (it as? JsonObject)?.let(Instance::from) }.orEmpty()

    /** The model for this conversation and, as the desktop picker saves it, the bot's own from now on. */
    suspend fun setModel(botId: String, threadId: String, selection: ModelSelection) {
        request("PATCH", "/api/bots/$botId/tasks/${enc(threadId)}", buildJsonObject {
            put("modelSelection", buildJsonObject {
                selection.instanceId?.let { put("instanceId", it) }; selection.model?.let { put("model", it) }; selection.effort?.let { put("effort", it) }
            })
            put("updateBotDefault", true)
        })
    }

    suspend fun soul(botId: String): Soul {
        val o = obj("GET", "/api/bots/$botId/soul")
        return Soul(o.str("soul").orEmpty(), o.long("limit"))
    }

    suspend fun setSoul(botId: String, text: String) {
        request("PATCH", "/api/bots/$botId/profile", buildJsonObject { put("soul", text) })
    }

    /** MEMORY.md first, then the topic notes, newest first (server/memory-store.ts memoryOverview). */
    suspend fun memoryFiles(botId: String): List<String> {
        val o = obj("GET", "/api/bots/$botId/memory")
        return listOf("MEMORY.md") + o.arr("topics")?.mapNotNull { (it as? JsonObject)?.str("path") }.orEmpty()
    }

    /** The note's text and the hash a save must name, so a save never overwrites what the bot wrote meanwhile. */
    suspend fun memoryFile(botId: String, path: String): Pair<String, String> {
        val o = obj("GET", "/api/bots/$botId/memory/file?path=${enc(path)}")
        return o.str("text").orEmpty() to o.str("hash").orEmpty()
    }

    suspend fun saveMemoryFile(botId: String, path: String, text: String, expectedHash: String): String {
        val o = obj("PUT", "/api/bots/$botId/memory/file", buildJsonObject { put("path", path); put("text", text); put("expectedHash", expectedHash) })
        return o.str("hash").orEmpty()
    }

    suspend fun deleteMemoryFile(botId: String, path: String) {
        request("DELETE", "/api/bots/$botId/memory/file?path=${enc(path)}")
    }

    suspend fun skills(botId: String): List<Skill> =
        obj("GET", "/api/bots/$botId/skills").arr("skills")?.mapNotNull { (it as? JsonObject)?.let(Skill::from) }.orEmpty()

    suspend fun setSkillEnabled(botId: String, name: String, enabled: Boolean) {
        request("PATCH", "/api/bots/$botId/skills/${enc(name)}", buildJsonObject { put("enabled", enabled) })
    }

    suspend fun skillText(botId: String, name: String): String = obj("GET", "/api/bots/$botId/skills/${enc(name)}").str("text").orEmpty()

    /** Whether this workspace is a Cloud home, where a bot's computer is its own screen (src/mobile/PhoneBrowserTakeover.tsx). */
    suspend fun cloudHome(): Boolean = obj("GET", "/api/config").bool("cloudHome") == true

    /** `GET /api/bots/:id/browser/live`: the bot's browser as server-sent events until the stream ends or the caller cancels. */
    fun browserLive(botId: String, width: Int, height: Int, resume: String?, threadId: String?): Flow<LiveEvent> = flow {
        val query = buildList {
            add("width=$width"); add("height=$height"); add("together=1")
            if (!resume.isNullOrEmpty()) add("resume=${enc(resume)}")
            if (threadId != null) add("threadId=${enc(threadId)}")
        }.joinToString("&")
        val reply = transport.call("GET", "/api/bots/$botId/browser/live?$query", mapOf("Accept" to "text/event-stream"), stream = true, timeoutMs = 30_000)
        val unblock = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { reply.close() }
        try {
            if (!reply.ok) {
                val answer = reply.json() as? JsonObject
                emit(LiveEvent.Failed(reply.status >= 500 || reply.status == 0, answer?.str("error") ?: "The workspace answered ${reply.status}", false))
                return@flow
            }
            for (event in Sse.events(reply.body.bufferedReader().lineSequence())) {
                if (!currentCoroutineContext().isActive) break
                LiveEvent.parse(event.event, event.data)?.let { emit(it) }
            }
        } finally {
            unblock?.dispose()
            reply.close()
        }
    }.flowOn(Dispatchers.IO)

    suspend fun browserAction(botId: String, viewerId: String, body: JsonElement): JsonObject? {
        val o = body as? JsonObject ?: return null
        val sent = buildJsonObject { o.forEach { (k, v) -> put(k, v) }; put("viewerId", viewerId) }
        return request("POST", "/api/bots/$botId/browser/action", sent, timeoutMs = 120_000) as? JsonObject
    }

    suspend fun answerCard(botId: String, threadId: String, message: Message, reply: CardReply) {
        val card = message.card ?: return
        val requestId = card.str("requestId")
        if (requestId != null) {
            val tool = card["tool"] != null
            val body = buildJsonObject {
                put("requestId", requestId)
                when (reply) {
                    CardReply.Dismiss -> if (tool) { put("behavior", "deny"); put("message", "Dismissed by user.") } else { put("behavior", "answer"); put("message", "") }
                    is CardReply.Answer -> { put("behavior", "answer"); put("message", reply.text) }
                    is CardReply.Choose -> when {
                        !tool -> { put("behavior", "answer"); put("message", reply.option) }
                        reply.option == "Allow for this task" -> { put("behavior", "allow"); put("always", true) }
                        reply.option == "Deny" -> put("behavior", "deny")
                        else -> put("behavior", "allow")
                    }
                }
            }
            request("POST", "/api/threads/${enc(threadId)}/respond", body)
            return
        }
        val answer = when (reply) { is CardReply.Choose -> reply.option; is CardReply.Answer -> reply.text; CardReply.Dismiss -> null }
        request("PATCH", "/api/bots/$botId/cards/${enc(message.id)}", buildJsonObject {
            if (answer != null) put("answered", answer) else put("dismissed", true)
        })
        if (answer != null) send(botId, null, threadId, answer)
    }

    suspend fun search(query: String, limit: Int = 40): List<SearchHit> =
        obj("GET", "/api/search?q=${enc(query)}&limit=$limit").arr("hits")?.mapNotNull { (it as? JsonObject)?.let(SearchHit::from) }.orEmpty()

    suspend fun createBot(name: String, color: String?, body: String?): Bot? =
        obj("POST", "/api/bots", buildJsonObject {
            put("name", name)
            if (color != null) put("color", color)
            if (body != null) put("mascotBody", body)
        }).obj("bot")?.let { Bot.from(it) }

    suspend fun patchBot(botId: String, patch: JsonObject): Bot? = obj("PATCH", "/api/bots/$botId", patch).obj("bot")?.let { Bot.from(it) }

    suspend fun newTask(botId: String): Bot? =
        obj("POST", "/api/bots/$botId/tasks", buildJsonObject { put("greet", true) }).obj("bot")?.let { Bot.from(it) }

    suspend fun switchTask(botId: String, threadId: String, messages: Int = 40): Bot? =
        obj("POST", "/api/bots/$botId/tasks/${enc(threadId)}?messages=$messages", JsonObject(emptyMap())).obj("bot")?.let { Bot.from(it) }

    suspend fun renameTask(botId: String, threadId: String, title: String) {
        request("PATCH", "/api/bots/$botId/tasks/${enc(threadId)}", buildJsonObject { put("title", title) })
    }

    suspend fun deleteTask(botId: String, threadId: String) {
        request("DELETE", "/api/bots/$botId/tasks/${enc(threadId)}")
    }

    suspend fun older(threadId: String, before: String?, limit: Int = 40): OlderPage {
        val o = obj("GET", "/api/threads/${enc(threadId)}/messages?limit=$limit" + (before?.let { "&before=${enc(it)}" } ?: ""))
        return OlderPage(o.arr("messages")?.mapNotNull { (it as? JsonObject)?.let(Message::from) }.orEmpty(), o.bool("hasMore") == true)
    }

    /** Images go to `/api/attachments`, other files to `/api/files` (src/lib/composer-attachments.ts). */
    suspend fun upload(name: String, mime: String, bytes: ByteArray): Uploaded = withContext(Dispatchers.IO) {
        val image = mime.startsWith("image/") && mime != "image/svg+xml"
        val uploadId = UUID.randomUUID().toString()
        val path = if (image) "/api/attachments?uploadId=$uploadId" else "/api/files?name=${enc(name)}&uploadId=$uploadId"
        transport.call("POST", path, mapOf("Content-Type" to mime), bytes, timeoutMs = 120_000).use { reply ->
            val answer = reply.json() as? JsonObject
            if (!reply.ok || answer == null) throw HttpError(reply.status, answer)
            val saved = answer.str("path") ?: throw HttpError(reply.status, answer)
            val savedMime = answer.str("mime")
            Uploaded(saved, answer.str("name") ?: name, answer.long("bytes") ?: bytes.size.toLong(), savedMime, image || savedMime?.startsWith("image/") == true)
        }
    }

    /** The bytes of a server-named attachment image, or null for any path the server did not name. */
    suspend fun attachmentBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        val name = path.substringAfterLast('/')
        if (!Regex("^[A-Za-z0-9-]+\\.(png|jpg|gif|webp)$").matches(name)) return@withContext null
        transport.call("GET", "/api/attachments/${enc(name)}", timeoutMs = 60_000).use { if (it.ok) it.body.readBytes() else null }
    }

    /** A file a message attached, by the path the message names; the workspace checks the message really carries it. */
    suspend fun fileBytes(threadId: String, messageId: String, path: String): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("path", path) }.toString().toByteArray()
        transport.call("POST", "/api/threads/${enc(threadId)}/messages/${enc(messageId)}/file", mapOf("Content-Type" to "application/json"), body, timeoutMs = 120_000).use {
            if (!it.ok) throw HttpError(it.status, it.json())
            it.body.readBytes()
        }
    }

    suspend fun routines(): List<Routine> =
        obj("GET", "/api/routines").arr("routines")?.mapNotNull { (it as? JsonObject)?.let(Routine::from) }.orEmpty()

    suspend fun setRoutineEnabled(id: String, enabled: Boolean): Routine? =
        obj("PATCH", "/api/routines/${enc(id)}", buildJsonObject { put("enabled", enabled) }).obj("routine")?.let(Routine::from)

    suspend fun runRoutine(id: String) {
        request("POST", "/api/routines/${enc(id)}/run", JsonObject(emptyMap()))
    }

    suspend fun devices(): List<Device> {
        val o = obj("GET", "/api/mobile/devices")
        val current = o.str("current")
        return o.arr("devices")?.mapNotNull { (it as? JsonObject)?.let(Device::from)?.let { d -> d.copy(current = d.id == current) } }.orEmpty()
    }

    suspend fun forgetDevice(id: String) {
        request("DELETE", "/api/mobile/devices/${enc(id)}")
    }

    /** `GET /api/mobile/routes`: the ways the workspace can be reached now, and the relay channel this phone holds. */
    suspend fun routes(): RoutesAnswer {
        val o = obj("GET", "/api/mobile/routes")
        val list = buildJsonArray {
            o.arr("https")?.forEach { add(it) }
            o.arr("companion")?.forEach { add(it) }
        }
        val relay = o.obj("relay")
        return RoutesAnswer(Links.routes(list), relay?.let { r ->
            val base = r.str("base"); val channel = r.str("channel"); val agentPub = r.str("agentPub")
            if (base != null && channel != null && agentPub != null) RelayGrant(base, channel, agentPub) else null
        }, o.containsKey("relay") && relay == null)
    }

    suspend fun openRelay(pub: String, verifier: String): JsonObject =
        obj("POST", "/api/mobile/relay", buildJsonObject { put("pub", pub); put("verifier", verifier) })
}
