package bot.dusk.nativeapp.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Who answers a message in a room that names nobody; the wire's `defaultResponder`. */
sealed interface Responder {
    /** Every member answers, side by side. */
    data object Everyone : Responder
    /** Only the members a message @mentions answer. */
    data object Mentions : Responder
    /** dusk picks the member best placed to answer each message. */
    data object Auto : Responder
    /** One member answers; as [leader] it may hand parts to the others. */
    data class Member(val botId: String, val leader: Boolean = false) : Responder

    fun toJson(): JsonObject = buildJsonObject {
        when (this@Responder) {
            Everyone -> put("kind", "everyone")
            Mentions -> put("kind", "mentions")
            Auto -> put("kind", "auto")
            is Member -> {
                put("kind", "member")
                put("botId", botId)
                if (leader) put("leader", true)
            }
        }
    }

    companion object {
        fun from(o: JsonObject?): Responder? = when (o?.str("kind")) {
            "everyone" -> Everyone
            "mentions" -> Mentions
            "auto" -> Auto
            "member" -> o.str("botId")?.let { Member(it, o.bool("leader") == true) }
            else -> null
        }
    }
}

val Room.responder: Responder? get() = Responder.from(raw.obj("defaultResponder"))

/** A one-to-one channel the workspace keeps for a bot, not a room people made. */
val Room.direct: Boolean get() = raw.bool("dm") == true

/** Moves [botIds] into this order where they stand in [all]; every other id keeps its place. */
fun reordered(all: List<String>, botIds: List<String>): List<String> {
    val moving = botIds.filter { it in all }.distinct()
    val slots = all.withIndex().filter { it.value in moving }.map { it.index }
    val next = all.toMutableList()
    slots.forEachIndexed { i, slot -> next[slot] = moving[i] }
    return next
}

/** The @names in [text] that are members, as their ids, in the order written; a longer name wins over one it contains. */
fun mentioned(text: String, members: List<Bot>): List<String> {
    val found = mutableListOf<Pair<Int, String>>()
    var rest = text
    members.filter { it.name.isNotBlank() }.sortedByDescending { it.name.length }.forEach { bot ->
        val pattern = Regex("(^|\\s)@" + Regex.escape(bot.name) + "(?=$|[\\s.,!?;:])", RegexOption.IGNORE_CASE)
        val match = pattern.find(rest) ?: return@forEach
        found += match.range.first to bot.id
        rest = rest.replaceRange(match.range, " ".repeat(match.value.length))
    }
    return found.sortedBy { it.first }.map { it.second }
}
