package bot.dusk.nativeapp.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

@Serializable
data class ModelSelection(val instanceId: String? = null, val model: String? = null, val effort: String? = null)

@Serializable
data class Attachment(val kind: String, val path: String, val mime: String = "", val name: String? = null, val bytes: Long? = null, val durationMs: Long? = null, val text: String? = null)

/** A transcript row (shared/wire.ts WireMessage). Card, tool and widget data stay as JSON: each kind reads its own. */
data class Message(
    val id: String,
    val role: String,
    val kind: String,
    val at: Long,
    val text: String,
    val parentId: String?,
    val sendId: String?,
    val from: String?,
    val tool: JsonObject?,
    val card: JsonObject?,
    val attachments: List<Attachment>,
    val raw: JsonObject,
) {
    val isUser get() = role == "user"
    val reactions: List<Reaction> get() = raw.arr("reactions")?.mapNotNull { (it as? JsonObject)?.let(Reaction::from) }.orEmpty()

    /** The person's own reactions; a bot's reactor key starts with `bot:` (shared/reactions.ts). */
    val mine: Set<String> get() = reactions.filter { it.by == "user" }.mapTo(HashSet()) { it.emoji }
    val hidden get() = raw.bool("quietRun") == true || raw.bool("autoSummary") == true || kind == "digest" || raw.obj("routineStart") != null

    companion object {
        fun from(o: JsonObject): Message? {
            val id = o.str("id") ?: return null
            return Message(
                id = id,
                role = o.str("role") ?: "bot",
                kind = o.str("kind") ?: "text",
                at = o.long("at") ?: 0,
                text = o.str("text").orEmpty(),
                parentId = o.str("parentId"),
                sendId = o.str("sendId"),
                from = o.str("from") ?: o.obj("from")?.str("botId"),
                tool = o.obj("tool"),
                card = o.obj("card"),
                attachments = o.arr("attachments")?.mapNotNull { runCatching { WireJson.decodeFromJsonElement(Attachment.serializer(), it) }.getOrNull() }.orEmpty(),
                raw = o,
            )
        }
    }
}

data class Reaction(val emoji: String, val by: String, val name: String?) {
    companion object {
        /** Every reaction a client offers and the server accepts, in the order clients show them (shared/reactions.ts). */
        val ALL = listOf("👍", "👎", "❤️", "😂", "🎉", "👀")
        fun from(o: JsonObject): Reaction? {
            val emoji = o.str("emoji") ?: return null
            return Reaction(emoji, o.str("by").orEmpty(), o.str("name"))
        }
    }
}

/** Reactions grouped for display: each emoji once, with its count and whether the person is among them. */
fun List<Reaction>.tally(): List<Triple<String, Int, Boolean>> =
    groupBy { it.emoji }.map { (emoji, list) -> Triple(emoji, list.size, list.any { it.by == "user" }) }

data class Task(
    val threadId: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val unread: Boolean,
    val busy: Boolean,
    val activity: String?,
    val pinned: Boolean,
    val archived: Boolean,
    val hidden: Boolean,
) {
    companion object {
        fun from(o: JsonObject): Task? {
            val threadId = o.str("threadId") ?: return null
            val created = o.long("createdAt") ?: 0
            return Task(
                threadId, o.str("title").orEmpty(), created, o.long("updatedAt") ?: o.long("lastThreadOrderAt") ?: created,
                o.bool("unread") == true, o.bool("busy") == true, o.str("activity"), o.bool("pinned") == true,
                o.long("archivedAt") != null, o.str("routineRunId") != null || o.bool("botApi") == true,
            )
        }
    }
}

data class Bot(
    val id: String,
    val name: String,
    val title: String,
    val description: String,
    val color: String,
    val body: String?,
    val avatarUrl: String?,
    val threadId: String,
    val unread: Boolean,
    val pinned: Boolean,
    val hidden: Boolean,
    val notifications: Boolean,
    val section: String?,
    val model: ModelSelection?,
    val approvalMode: String?,
    val tasks: List<Task>,
    val messages: List<Message>?,
    val hasMore: Boolean,
    val raw: JsonObject,
) {
    val task get() = tasks.firstOrNull { it.threadId == threadId }
    val busy get() = task?.busy == true || task?.activity == "working"
    val waitingOnYou get() = task?.activity == "waiting-on-you"
    val updatedAt get() = tasks.maxOfOrNull { it.updatedAt } ?: (raw.long("createdAt") ?: 0)
    val pinnedMessageId get() = raw.str("pinnedMessageId")?.takeIf { it.isNotEmpty() }

    /** `computer`: auto, browser, vm, off and the like; `browser`: false when the bot has no browser at all. */
    val computer get() = raw.str("computer") ?: "auto"
    val hasBrowser get() = raw.bool("browser") != false

    companion object {
        fun from(o: JsonObject, previous: Bot? = null): Bot? {
            val id = o.str("id") ?: return null
            val messages = o.arr("messages")?.mapNotNull { (it as? JsonObject)?.let(Message::from) }
            return Bot(
                id = id,
                name = o.str("name").orEmpty(),
                title = o.str("title").orEmpty(),
                description = o.str("description").orEmpty(),
                color = o.str("color") ?: "blue",
                body = o.str("mascotBody"),
                avatarUrl = o.str("avatarUrl"),
                threadId = o.str("threadId").orEmpty(),
                unread = o.bool("unread") == true,
                pinned = o.bool("pinned") == true,
                hidden = o.bool("hidden") == true,
                notifications = o.bool("notifications") != false,
                section = o.str("section"),
                model = o.obj("modelSelection")?.let { runCatching { WireJson.decodeFromJsonElement(ModelSelection.serializer(), it) }.getOrNull() },
                approvalMode = o.str("approvalMode"),
                tasks = o.arr("tasks")?.mapNotNull { (it as? JsonObject)?.let(Task::from) } ?: previous?.tasks.orEmpty(),
                messages = messages ?: previous?.messages,
                hasMore = o.bool("hasMore") ?: previous?.hasMore ?: false,
                raw = o,
            )
        }
    }
}

data class Room(
    val id: String,
    val name: String,
    val threadId: String,
    val memberIds: List<String>,
    val unread: Boolean,
    val working: Boolean,
    val section: String?,
    val createdAt: Long,
    val messages: List<Message>?,
    val raw: JsonObject,
) {
    companion object {
        fun from(o: JsonObject, previous: Room? = null): Room? {
            val id = o.str("id") ?: return null
            return Room(
                id, o.str("name").orEmpty(), o.str("threadId").orEmpty(),
                o.arr("memberIds")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                o.bool("unread") == true, o.bool("working") == true, o.str("section"), o.long("createdAt") ?: 0,
                o.arr("messages")?.mapNotNull { (it as? JsonObject)?.let(Message::from) } ?: previous?.messages,
                o,
            )
        }
    }
}

val Room.pinnedMessageId get() = raw.str("pinnedMessageId")?.takeIf { it.isNotEmpty() }

data class ModelOption(val id: String, val label: String, val provider: String?, val efforts: List<String>)

/** An AI engine the workspace can run bots on (src/state/instance-info.ts), with the models it lists. */
data class Instance(val id: String, val name: String, val kind: String, val available: Boolean, val reason: String?, val defaultModel: String?, val models: List<ModelOption>, val efforts: List<String>) {
    companion object {
        private fun strings(a: JsonArray?) = a?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        fun from(o: JsonObject): Instance? {
            val id = o.str("instanceId") ?: return null
            val models = o.obj("models")
            val snapshot = o.obj("snapshot")
            return Instance(
                id, o.str("displayName") ?: id, o.str("driverKind").orEmpty(),
                snapshot?.str("state") != "unavailable", snapshot?.str("reason"),
                models?.str("default"),
                models?.arr("options")?.mapNotNull { (it as? JsonObject)?.let { m ->
                    m.str("id")?.let { mid -> ModelOption(mid, m.str("label") ?: mid, m.str("provider"), strings(m.arr("effortLevels"))) }
                } }.orEmpty(),
                strings(o.obj("capabilities")?.arr("effortLevels")),
            )
        }
    }
}

/** A skill the bot can use (server/routes/bot-skills.ts). */
data class Skill(val name: String, val description: String, val enabled: Boolean, val origin: String?) {
    companion object {
        fun from(o: JsonObject): Skill? = o.str("name")?.let { Skill(it, o.str("description").orEmpty(), o.bool("enabled") != false, o.str("origin")) }
    }
}

/** The bot's standing instructions, its soul (GET /api/bots/:id/soul). */
data class Soul(val text: String, val limit: Long?)

data class Snapshot(val bots: List<Bot>, val rooms: List<Room>, val sections: List<String>, val cursor: String?) {
    /** As `GET /api/bots` answers, each conversation cut to its last [messages], for keeping on the phone. */
    fun toJson(messages: Int = 60): JsonObject = buildJsonObject {
        fun withMessages(raw: JsonObject, list: List<Message>?) = JsonObject(raw - "messages" + (list?.let { mapOf("messages" to JsonArray(it.takeLast(messages).map { m -> m.raw })) } ?: emptyMap()))
        put("bots", JsonArray(bots.map { withMessages(it.raw, it.messages) }))
        put("groups", JsonArray(rooms.map { withMessages(it.raw, it.messages) }))
        put("sections", JsonArray(sections.map(::JsonPrimitive)))
    }

    companion object {
        fun from(o: JsonObject): Snapshot {
            val bots = o.arr("bots")?.mapNotNull { (it as? JsonObject)?.let { b -> Bot.from(b) } }.orEmpty()
            val rooms = o.arr("groups")?.mapNotNull { (it as? JsonObject)?.let { g -> Room.from(g) } }.orEmpty()
            val sections = o.arr("sections")?.mapNotNull { s -> (s as? JsonPrimitive)?.contentOrNull ?: (s as? JsonObject)?.str("name") }.orEmpty()
            return Snapshot(bots, rooms, sections, o.str("cursor"))
        }
    }
}

/** One frame of `/api/events` (shared/wire.ts ServerFrame); the kinds the phone acts on are typed, the rest kept raw. */
sealed interface Frame {
    data class Hello(val cursor: String?, val resumed: Boolean) : Frame
    data class BotChanged(val bot: JsonObject) : Frame
    data class BotDeleted(val botId: String) : Frame
    data class Order(val botIds: List<String>) : Frame
    data class RoomChanged(val room: JsonObject) : Frame
    data class RoomDeleted(val roomId: String) : Frame
    data class MessageAdded(val threadId: String, val message: Message, val patch: Boolean) : Frame
    data class Runtime(val threadId: String, val type: String, val streamKind: String?, val delta: String?, val event: JsonObject) : Frame
    data class Notify(val notification: JsonObject) : Frame
    data class Sections(val sections: List<String>) : Frame
    /** The home is going to sleep; [byOwner] when its owner paused it. */
    data class PowerOff(val byOwner: Boolean) : Frame
    data class Other(val kind: String, val raw: JsonObject) : Frame

    companion object {
        fun parse(o: JsonObject): Frame? = when (val kind = o.str("kind")) {
            null -> null
            "hello" -> Hello(o.str("cursor"), o.bool("resumed") == true)
            "bot" -> o.obj("bot")?.let(::BotChanged)
            "bot.deleted" -> o.str("botId")?.let(::BotDeleted)
            "bots.order" -> Order(o.arr("botIds")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty())
            "group" -> o.obj("group")?.let(::RoomChanged)
            "group.deleted" -> o.str("groupId")?.let(::RoomDeleted)
            "message", "message.patch" -> {
                val message = o.obj("message")?.let(Message::from)
                val thread = o.str("threadId")
                if (message != null && thread != null) MessageAdded(thread, message, kind == "message.patch") else null
            }
            "runtime" -> o.obj("event")?.let { e -> Runtime(e.str("threadId").orEmpty(), e.str("type").orEmpty(), e.str("streamKind"), e.str("delta"), e) }
            "notify" -> o.obj("notification")?.let(::Notify)
            "power" -> if (o.str("state") == "sleeping") PowerOff(o.str("by") == "owner") else Other(kind, o)
            "sections" -> Sections(o.arr("sections")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty())
            else -> Other(kind, o)
        }
    }
}

data class SearchHit(val botId: String?, val groupId: String?, val threadId: String?, val messageId: String?, val title: String, val snippet: String, val at: Long, val raw: JsonObject) {
    companion object {
        fun from(o: JsonObject) = SearchHit(
            o.str("botId"), o.str("groupId"), o.str("threadId"), o.str("messageId"),
            o.str("name") ?: o.str("title").orEmpty(),
            o.str("snippet") ?: o.str("text").orEmpty(), o.long("at") ?: 0, o,
        )
    }
}

fun JsonElement?.asObject(): JsonObject? = this as? JsonObject
