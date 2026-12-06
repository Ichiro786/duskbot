package bot.dusk.nativeapp.data

import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.protocol.CardReply
import bot.dusk.nativeapp.protocol.Connected
import bot.dusk.nativeapp.protocol.Connector
import bot.dusk.nativeapp.protocol.Frame
import bot.dusk.nativeapp.protocol.HttpError
import bot.dusk.nativeapp.protocol.Message
import bot.dusk.nativeapp.protocol.RelayGoneException
import bot.dusk.nativeapp.protocol.Room
import bot.dusk.nativeapp.protocol.Route
import bot.dusk.nativeapp.protocol.WorkspaceClient
import bot.dusk.nativeapp.protocol.arr
import bot.dusk.nativeapp.protocol.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

sealed interface Link {
    data object Connecting : Link
    data class Online(val route: String) : Link
    data class Offline(val reason: String, val retryAt: Long) : Link
    data object Removed : Link
}

data class Upload(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val path: String? = null,
    val image: Boolean = false,
    val failed: String? = null,
    val preview: ByteArray? = null,
)

data class WorkspaceState(
    val link: Link = Link.Connecting,
    val loaded: Boolean = false,
    val bots: List<Bot> = emptyList(),
    val rooms: List<Room> = emptyList(),
    val sections: List<String> = emptyList(),
    val streaming: Map<String, String> = emptyMap(),
    val working: Set<String> = emptySet(),
    val failedSends: Set<String> = emptySet(),
    val olderLoading: Set<String> = emptySet(),
    val noOlder: Set<String> = emptySet(),
)

data class Notice(val title: String, val body: String, val botId: String?, val threadId: String?)

/** One paired place, live: its bots and rooms from the snapshot, kept current by `/api/events`, reconnecting with backoff. */
class Workspace(
    private val scope: CoroutineScope,
    initial: SavedPlace,
    private val remember: suspend (SavedPlace) -> Unit,
) {
    var saved: SavedPlace = initial
        private set
    private val _state = MutableStateFlow(WorkspaceState())
    val state: StateFlow<WorkspaceState> = _state
    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 16)
    val notices: SharedFlow<Notice> = _notices
    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val errors: SharedFlow<String> = _errors

    @Volatile var client: WorkspaceClient? = null
        private set
    private var loop: Job? = null
    private val retryNow = Channel<Unit>(Channel.CONFLATED)
    private val restart = Channel<Unit>(Channel.CONFLATED)
    private var cursor: String? = null
    private val clearing = mutableMapOf<String, Job>()

    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch { run() }
    }

    fun retry() { retryNow.trySend(Unit) }

    /** The phone's network came back or changed: try at once, and drop a live stream that may be bound to the old network. */
    fun nudge(networkChanged: Boolean) {
        when (_state.value.link) {
            is Link.Offline -> retryNow.trySend(Unit)
            is Link.Online -> if (networkChanged) {
                retryNow.trySend(Unit)
                restart.trySend(Unit)
            }
            Link.Connecting, Link.Removed -> Unit
        }
    }

    fun stop() {
        loop?.cancel()
        client?.transport?.close()
        client = null
    }

    private suspend fun run() {
        var attempt = 0
        var extra: List<Route> = emptyList()
        while (true) {
            _state.update { it.copy(link = Link.Connecting) }
            try {
                val connected = Connector(saved.place, saved.token, saved.relay).connect(extra)
                attempt = 0
                adopt(connected)
                runCatching { connected.client.routes() }.getOrNull()?.let { answer ->
                    extra = answer.direct
                    val relay = answer.relay
                    val place = saved.place
                    val next = place.copy(
                        via = (place.via.filter { it is Route.Relay } + answer.direct).distinct(),
                        relayBase = relay?.base ?: place.relayBase,
                        relayChannel = relay?.channel ?: place.relayChannel,
                        agentPub = relay?.agentPub ?: place.agentPub,
                        lastRoute = connected.route,
                    )
                    if (next != place) { saved = saved.copy(place = next); remember(saved) }
                }
                listenUntilRestart(connected.client)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpError) {
                if (e.status == 401) { _state.update { it.copy(link = Link.Removed) }; return }
                offline(describe(e), attempt++)
            } catch (e: RelayGoneException) {
                offline("The relay no longer knows this phone", attempt++)
            } catch (e: Exception) {
                offline(describe(e), attempt++)
            }
        }
    }

    private fun describe(e: Throwable): String = when (e) {
        is HttpError -> "The workspace answered ${e.status}"
        is java.net.UnknownHostException, is java.net.ConnectException -> "Can't reach ${saved.place.label}"
        is java.net.SocketTimeoutException, is kotlinx.coroutines.TimeoutCancellationException -> "${saved.place.label} isn't answering"
        else -> e.message?.takeIf { it.length < 80 } ?: "Connection lost"
    }

    private suspend fun offline(reason: String, attempt: Int) {
        client?.transport?.close()
        client = null
        val wait = Connector.backoff(attempt)
        _state.update { it.copy(link = Link.Offline(reason, System.currentTimeMillis() + wait)) }
        select<Unit> {
            retryNow.onReceive { }
            onTimeout(wait) { }
        }
    }

    private fun adopt(connected: Connected) {
        client?.transport?.close()
        client = connected.client
        cursor = connected.snapshot.cursor
        val previous = _state.value.bots.associateBy { it.id }
        _state.update {
            it.copy(
                link = Link.Online(connected.route),
                loaded = true,
                bots = connected.snapshot.bots.map { bot -> keepTranscript(bot, previous[bot.id]) },
                rooms = connected.snapshot.rooms,
                sections = connected.snapshot.sections,
            )
        }
    }

    private fun keepTranscript(bot: Bot, previous: Bot?): Bot {
        if (previous == null || previous.threadId != bot.threadId) return bot
        val older = previous.messages.orEmpty()
        val fresh = bot.messages ?: return bot.copy(messages = previous.messages)
        val firstFresh = fresh.firstOrNull()?.id ?: return bot
        val kept = older.takeWhile { it.id != firstFresh }.filter { o -> fresh.none { it.id == o.id } && !o.id.startsWith(LOCAL) }
        return bot.copy(messages = if (fresh.any { f -> older.any { it.id == f.id } }) kept + fresh else fresh, hasMore = if (kept.isNotEmpty()) previous.hasMore else bot.hasMore)
    }

    private suspend fun listenUntilRestart(client: WorkspaceClient) {
        while (restart.tryReceive().isSuccess) Unit
        coroutineScope {
            val listening = async { listen(client) }
            select<Unit> {
                listening.onAwait { }
                restart.onReceive {
                    listening.cancel()
                    throw java.io.IOException("The network changed")
                }
            }
        }
    }

    private suspend fun listen(client: WorkspaceClient) {
        client.events(cursor).collect { (id, frame) ->
            if (id != null) cursor = id
            apply(frame, client)
        }
        throw java.io.IOException("The event stream ended")
    }

    private suspend fun apply(frame: Frame, client: WorkspaceClient) {
        when (frame) {
            is Frame.Hello -> {
                if (frame.cursor != null) cursor = frame.cursor
                if (!frame.resumed && _state.value.loaded) {
                    val snapshot = client.snapshot()
                    val previous = _state.value.bots.associateBy { it.id }
                    _state.update { it.copy(bots = snapshot.bots.map { b -> keepTranscript(b, previous[b.id]) }, rooms = snapshot.rooms, sections = snapshot.sections) }
                }
            }
            is Frame.BotChanged -> _state.update { s ->
                val id = frame.bot.str("id") ?: return@update s
                val previous = s.bots.firstOrNull { it.id == id }
                val next = Bot.from(frame.bot, previous) ?: return@update s
                val fixed = if (previous != null && previous.threadId != next.threadId && frame.bot["messages"] == null) next.copy(messages = null, hasMore = false) else next
                s.copy(bots = if (previous == null) s.bots + fixed else s.bots.map { if (it.id == id) fixed else it })
            }
            is Frame.BotDeleted -> _state.update { s -> s.copy(bots = s.bots.filterNot { it.id == frame.botId }) }
            is Frame.Order -> _state.update { s ->
                val rank = frame.botIds.withIndex().associate { it.value to it.index }
                s.copy(bots = s.bots.sortedBy { rank[it.id] ?: Int.MAX_VALUE })
            }
            is Frame.RoomChanged -> _state.update { s ->
                val id = frame.room.str("id") ?: return@update s
                val previous = s.rooms.firstOrNull { it.id == id }
                val next = Room.from(frame.room, previous) ?: return@update s
                s.copy(rooms = if (previous == null) s.rooms + next else s.rooms.map { if (it.id == id) next else it })
            }
            is Frame.RoomDeleted -> _state.update { s -> s.copy(rooms = s.rooms.filterNot { it.id == frame.roomId }) }
            is Frame.Sections -> _state.update { it.copy(sections = frame.sections) }
            is Frame.MessageAdded -> {
                _state.update { s -> s.withMessage(frame.threadId, frame.message) }
                if (!frame.patch && !frame.message.isUser && frame.message.kind != "activity") {
                    _state.update { s -> s.copy(streaming = s.streaming - frame.threadId) }
                }
            }
            is Frame.Runtime -> runtime(frame)
            is Frame.Notify -> {
                val n = frame.notification
                _notices.tryEmit(Notice(n.str("title") ?: saved.place.label, n.str("body") ?: n.str("text").orEmpty(), n.str("botId"), n.str("threadId")))
            }
            is Frame.Other -> Unit
        }
    }

    private fun runtime(frame: Frame.Runtime) {
        val thread = frame.threadId.ifEmpty { return }
        when (frame.type) {
            "turn.started" -> {
                clearing.remove(thread)?.cancel()
                _state.update { it.copy(streaming = it.streaming - thread, working = it.working + thread) }
            }
            "content.delta" -> if (frame.streamKind == null || frame.streamKind == "assistant_text") {
                val delta = frame.delta ?: return
                _state.update { it.copy(streaming = it.streaming + (thread to (it.streaming[thread].orEmpty() + delta))) }
            }
            "turn.completed", "turn.failed", "turn.interrupted", "turn.aborted" -> {
                _state.update { it.copy(working = it.working - thread) }
                clearing.remove(thread)?.cancel()
                clearing[thread] = scope.launch {
                    delay(1_500)
                    _state.update { it.copy(streaming = it.streaming - thread) }
                }
            }
        }
    }

    private fun WorkspaceState.withMessage(thread: String, message: Message): WorkspaceState {
        fun merge(list: List<Message>?): List<Message>? {
            val current = list ?: return null
            val at = current.indexOfFirst { it.id == message.id || (message.sendId != null && it.sendId == message.sendId) }
            return if (at >= 0) current.toMutableList().also { it[at] = message } else current + message
        }
        val failed = message.sendId?.let { failedSends - it } ?: failedSends
        return copy(
            bots = bots.map { if (it.threadId == thread) it.copy(messages = merge(it.messages)) else it },
            rooms = rooms.map { if (it.threadId == thread) it.copy(messages = merge(it.messages)) else it },
            failedSends = failed,
        )
    }

    private fun need(): WorkspaceClient = client ?: throw IllegalStateException("${saved.place.label} isn't connected")

    private fun report(e: Throwable) {
        if (e is CancellationException) throw e
        val text = when (e) {
            is HttpError -> (e.answer as? JsonObject)?.str("error") ?: "The workspace refused (${e.status})"
            else -> e.message ?: "Something went wrong"
        }
        _errors.tryEmit(text)
    }

    fun act(block: suspend (WorkspaceClient) -> Unit) {
        scope.launch {
            try { block(need()) } catch (e: Exception) { report(e) }
        }
    }

    fun send(botId: String?, roomId: String?, threadId: String, text: String, replyToId: String? = null, sendId: String = UUID.randomUUID().toString()) {
        val local = Message(
            id = "$LOCAL$sendId", role = "user", kind = "text", at = System.currentTimeMillis(), text = text,
            parentId = null, sendId = sendId, from = null, tool = null, card = null, attachments = emptyList(),
            raw = JsonObject(mapOf("pending" to JsonPrimitive(true))),
        )
        _state.update { it.withMessage(threadId, local).copy(failedSends = it.failedSends - sendId) }
        scope.launch {
            try {
                need().send(botId, roomId, threadId, text, replyToId, sendId = sendId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(failedSends = it.failedSends + sendId) }
                report(e)
            }
        }
    }

    fun discardFailed(threadId: String, sendId: String) {
        _state.update { s ->
            fun drop(list: List<Message>?) = list?.filterNot { it.sendId == sendId && it.id.startsWith(LOCAL) }
            s.copy(
                bots = s.bots.map { if (it.threadId == threadId) it.copy(messages = drop(it.messages)) else it },
                rooms = s.rooms.map { if (it.threadId == threadId) it.copy(messages = drop(it.messages)) else it },
                failedSends = s.failedSends - sendId,
            )
        }
    }

    fun answer(botId: String, threadId: String, message: Message, reply: CardReply) = act { it.answerCard(botId, threadId, message, reply) }

    fun loadThread(botId: String, threadId: String) = act { client ->
        val bot = client.switchTask(botId, threadId) ?: return@act
        _state.update { s -> s.copy(bots = s.bots.map { if (it.id == botId) bot else it }) }
    }

    fun loadRoom(roomId: String, threadId: String) = act { client ->
        val page = client.older(threadId, null)
        _state.update { s -> s.copy(rooms = s.rooms.map { if (it.id == roomId && it.messages == null) it.copy(messages = page.messages) else it }) }
    }

    fun newTask(botId: String) = act { client ->
        val bot = client.newTask(botId) ?: return@act
        _state.update { s -> s.copy(bots = s.bots.map { if (it.id == botId) bot else it }) }
    }

    fun loadOlder(threadId: String) {
        val s = _state.value
        if (threadId in s.olderLoading || threadId in s.noOlder) return
        val list = s.bots.firstOrNull { it.threadId == threadId }?.messages ?: s.rooms.firstOrNull { it.threadId == threadId }?.messages ?: return
        val before = list.firstOrNull { !it.id.startsWith(LOCAL) }?.id ?: return
        _state.update { it.copy(olderLoading = it.olderLoading + threadId) }
        scope.launch {
            try {
                val page = need().older(threadId, before)
                _state.update { st ->
                    fun prepend(current: List<Message>?) = current?.let { c -> page.messages.filter { m -> c.none { it.id == m.id } } + c }
                    st.copy(
                        bots = st.bots.map { if (it.threadId == threadId) it.copy(messages = prepend(it.messages), hasMore = page.hasMore) else it },
                        rooms = st.rooms.map { if (it.threadId == threadId) it.copy(messages = prepend(it.messages)) else it },
                        noOlder = if (page.hasMore) st.noOlder else st.noOlder + threadId,
                    )
                }
            } catch (e: Exception) {
                report(e)
            } finally {
                _state.update { it.copy(olderLoading = it.olderLoading - threadId) }
            }
        }
    }

    suspend fun createBot(name: String, color: String?, body: String?): Bot? {
        val bot = need().createBot(name, color, body) ?: return null
        _state.update { s -> if (s.bots.any { it.id == bot.id }) s else s.copy(bots = s.bots + bot) }
        return bot
    }

    fun patchBot(botId: String, patch: JsonObject) = act { client ->
        val bot = client.patchBot(botId, patch) ?: return@act
        _state.update { s -> s.copy(bots = s.bots.map { if (it.id == botId) Bot.from(bot.raw, it) ?: it else it }) }
    }

    private fun mapThread(thread: String, change: (List<Message>) -> List<Message>) = _state.update { s ->
        s.copy(
            bots = s.bots.map { if (it.threadId == thread && it.messages != null) it.copy(messages = change(it.messages!!)) else it },
            rooms = s.rooms.map { if (it.threadId == thread && it.messages != null) it.copy(messages = change(it.messages!!)) else it },
        )
    }

    /** Shows the person's reaction at once; the workspace's `message.patch` then settles it, and a refusal puts it back. */
    fun react(threadId: String, message: Message, emoji: String) {
        val on = emoji !in message.mine
        fun toggled(m: Message): Message {
            val kept = m.raw.arr("reactions")?.filterNot { (it as? JsonObject)?.let { r -> r.str("by") == "user" && r.str("emoji") == emoji } == true }.orEmpty()
            val next = if (on) kept + buildJsonObject { put("emoji", emoji); put("by", "user"); put("at", System.currentTimeMillis()) } else kept
            return Message.from(JsonObject(m.raw + ("reactions" to JsonArray(next)))) ?: m
        }
        mapThread(threadId) { list -> list.map { if (it.id == message.id) toggled(it) else it } }
        scope.launch {
            try { need().react(threadId, message.id, emoji, on) } catch (e: Exception) {
                mapThread(threadId) { list -> list.map { if (it.id == message.id) message else it } }
                report(e)
            }
        }
    }

    fun pin(botId: String?, roomId: String?, threadId: String, messageId: String?) {
        fun with(raw: JsonObject) = JsonObject(raw + ("pinnedMessageId" to JsonPrimitive(messageId.orEmpty())))
        _state.update { s ->
            s.copy(
                bots = s.bots.map { if (roomId == null && it.id == botId) it.copy(raw = with(it.raw)) else it },
                rooms = s.rooms.map { if (it.id == roomId) it.copy(raw = with(it.raw)) else it },
            )
        }
        act { it.pinMessage(botId, roomId, threadId, messageId) }
    }

    /** Removes the message and everything after it at once, as the workspace will; the next snapshot of the bot confirms it. */
    fun truncate(botId: String, threadId: String, message: Message) {
        mapThread(threadId) { list -> list.indexOfFirst { it.id == message.id }.let { at -> if (at >= 0) list.subList(0, at) else list } }
        act { it.truncate(botId, threadId, message.id) }
    }

    /** Asks for the bot's last reply again: the person's last message, resent unchanged as an edit (src/components/ChatView.tsx). */
    fun regenerate(botId: String, threadId: String, lastUser: Message) = act { it.edit(botId, threadId, lastUser.id, lastUser.text) }

    companion object {
        const val LOCAL = "local-"
    }
}
