package bot.dusk.nativeapp.data

import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.protocol.CardReply
import bot.dusk.nativeapp.protocol.Connected
import bot.dusk.nativeapp.protocol.Connector
import bot.dusk.nativeapp.protocol.Frame
import bot.dusk.nativeapp.protocol.HttpError
import bot.dusk.nativeapp.protocol.Message
import bot.dusk.nativeapp.protocol.CloudWake
import bot.dusk.nativeapp.protocol.ConnectionLog
import bot.dusk.nativeapp.protocol.InstaBoxClient
import bot.dusk.nativeapp.protocol.InstaBoxError
import bot.dusk.nativeapp.protocol.InstaBoxLink
import bot.dusk.nativeapp.protocol.InstaBoxProblem
import bot.dusk.nativeapp.protocol.MachineState
import bot.dusk.nativeapp.protocol.MachineWake
import bot.dusk.nativeapp.protocol.Woke
import bot.dusk.nativeapp.protocol.Flushed
import bot.dusk.nativeapp.protocol.Outbox
import bot.dusk.nativeapp.protocol.Outgoing
import bot.dusk.nativeapp.protocol.Power
import bot.dusk.nativeapp.protocol.Snapshot
import bot.dusk.nativeapp.protocol.WakeOutcome
import bot.dusk.nativeapp.protocol.WakeStage
import bot.dusk.nativeapp.protocol.power
import bot.dusk.nativeapp.protocol.RelayGoneException
import bot.dusk.nativeapp.protocol.Room
import bot.dusk.nativeapp.protocol.Responder
import bot.dusk.nativeapp.protocol.reordered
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    /** A sleeping Cloud starting up: the machine first, then the workspace's own services. */
    data class Waking(val stage: WakeStage) : Link
    /** Connected, catching up on what changed: not live until the event stream says hello. */
    data object Syncing : Link
    data class Online(val route: String) : Link
    /** A Cloud asleep to save its owner money: the person's next message, or opening the app when they allow it, wakes it. */
    data object Asleep : Link
    /** The Cloud was woken too often this hour and won't start again before [until]. */
    data class Limited(val until: Long) : Link
    data class Offline(val reason: String, val retryAt: Long) : Link
    data object Removed : Link
    /** The Cloud was deleted. */
    data object Gone : Link
}

/** A message written now still reaches the workspace: everywhere but a removed phone or a deleted Cloud. */
val Link.takesMessages: Boolean get() = this !is Link.Removed && this !is Link.Gone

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

/**
 * One paired place, live: its bots and rooms from the snapshot, kept current by `/api/events`, reconnecting with backoff.
 * Its last conversations and unsent messages are kept in [store], so a sleeping Cloud still shows them. A Cloud found
 * asleep is woken only for the person: when they send, tap to wake, or open the app with [wakeOnOpen]; otherwise it
 * stays asleep and nothing asks it anything until one of those happens.
 */
/** The signed-in dusk account, when it owns this place's Cloud: it can start the machine from the control plane. */
interface CloudAccount {
    /** Whether this place is a Cloud the account owns; cheap, from what the account last said. */
    fun owns(): Boolean

    /** Whether the account last said this Cloud sleeps. */
    fun sleeping(): Boolean

    /** Asks the account service to wake it; `paused`: the provider's own pause page answered. False when it could not ask. */
    suspend fun wake(paused: Boolean): Boolean
}

class Workspace(
    private val scope: CoroutineScope,
    initial: SavedPlace,
    private val store: PlaceStore? = null,
    private val wakeOnOpen: () -> Boolean = { true },
    private val foreground: () -> Boolean = { true },
    private val account: CloudAccount? = null,
    private val instabox: InstaBoxClient = InstaBoxClient(),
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
    private val outbox = Outbox()
    private val sending = Mutex()
    @Volatile private var queued: List<Outgoing> = emptyList()
    @Volatile private var wantWake = false
    @Volatile private var heard = false
    @Volatile private var poweredOff = false
    private var route = ""
    private var keeping: Job? = null
    /** What this phone did to reach the workspace, for the person to read and share. */
    val log = ConnectionLog()
    /** InstaBox turned the key down for a reason only its owner can fix: nothing asks InstaBox again until it is replaced. */
    @Volatile private var machineRefused: InstaBoxProblem? = null
    /** A wake through InstaBox that failed holds the next automatic one off until then; the person asking wakes it at once. */
    @Volatile private var wakeHeldUntil = 0L

    fun start() {
        if (loop?.isActive == true) return
        wantWake = foreground() && wakeOnOpen()
        loop = scope.launch {
            restore()
            log.add(if (wantWake) "Opened; wakes the workspace if it sleeps" else "Opened")
            run()
        }
        keeping = scope.launch {
            launch { keepLog() }
            keepConversations()
        }
    }

    /** The person linked, replaced or removed the InstaBox machine this workspace runs on: tried again at once. */
    fun relink(link: InstaBoxLink?) {
        saved = saved.copy(instabox = link)
        machineRefused = null
        wakeHeldUntil = 0
        log.add(if (link == null) "InstaBox wake removed" else "InstaBox wake set up for machine ${link.machineName.ifBlank { "(unnamed)" }}")
        wantWake = true
        retryNow.trySend(Unit)
    }

    fun retry() { retryNow.trySend(Unit) }

    /** What the person calls it on this phone; nothing is sent to the workspace. */
    fun renamed(name: String?) { saved = saved.copy(name = name) }

    /** The person asked for the workspace: a sleeping Cloud starts now. */
    fun wake() {
        if (!wantWake) log.add("Wake asked for (a tap or a message)")
        wantWake = true
        wakeHeldUntil = 0
        retryNow.trySend(Unit)
    }

    /**
     * The app came to the front, or the phone's network came back or changed: try at once, drop a live stream that may be
     * bound to the old network, and wake a sleeping Cloud only when the person lets opening dusk bot wake it. Nothing here
     * keeps a Cloud awake: a Cloud that falls asleep while the app stays open sleeps until the next of these.
     */
    fun nudge(networkChanged: Boolean) {
        val link = _state.value.link
        if (link !is Link.Online && link !is Link.Syncing) log.add(if (networkChanged) "Network changed" else "Back in the app")
        when (link) {
            is Link.Offline -> {
                if (foreground() && wakeOnOpen()) wantWake = true
                retryNow.trySend(Unit)
            }
            is Link.Limited -> retryNow.trySend(Unit)
            Link.Asleep -> if (foreground() && wakeOnOpen()) wake()
            is Link.Online, Link.Syncing -> if (networkChanged) {
                retryNow.trySend(Unit)
                restart.trySend(Unit)
            }
            Link.Connecting -> if (foreground() && wakeOnOpen()) wantWake = true
            is Link.Waking, Link.Removed, Link.Gone -> Unit
        }
    }

    fun stop() {
        loop?.cancel()
        keeping?.cancel()
        client?.transport?.close()
        client = null
    }

    private fun wanted() = wantWake || queued.isNotEmpty()

    private fun queue(change: Outbox.() -> Unit) {
        outbox.change()
        queued = outbox.items
    }

    /** Shows the conversations kept from last time and queues again what was never sent, before the first connection. */
    private suspend fun restore() {
        val store = store ?: return
        runCatching { store.connectionLog() }.getOrNull()?.let { log.restore(ConnectionLog.decode(it)) }
        val kept = runCatching { store.snapshot() }.getOrNull()
        val waiting = runCatching { store.outbox() }.getOrNull()
        _state.update { s ->
            var next = if (kept != null && !s.loaded) s.copy(loaded = true, bots = kept.bots, rooms = kept.rooms, sections = kept.sections) else s
            waiting?.items?.forEach { item -> next = next.withMessage(item.threadId, local(item)) }
            next
        }
        if (waiting != null) sending.withLock { queue { waiting.items.forEach { add(it) } } }
    }

    private suspend fun keepLog() {
        val store = store ?: return
        log.entries.drop(1).collectLatest {
            delay(2_000)
            runCatching { store.saveConnectionLog(log.encode()) }
        }
    }

    /** Writes the conversations down a few seconds after they last changed, once the workspace itself has sent them. */
    private suspend fun keepConversations() {
        val store = store ?: return
        _state.map { Snapshot(it.bots, it.rooms, it.sections, null) }.distinctUntilChanged().collectLatest { snapshot ->
            delay(3_000)
            if (heard) runCatching { store.saveSnapshot(snapshot) }
        }
    }

    private suspend fun run() {
        var attempt = 0
        var extra: List<Route> = emptyList()
        while (true) {
            _state.update { it.copy(link = Link.Connecting) }
            try {
                val connected = open(extra) ?: continue
                log.add("Connected over ${connected.route.substringBefore(':')}")
                attempt = 0
                wantWake = false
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
            } catch (e: Stopped) {
                return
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

    private class Stopped : Exception()

    /**
     * Connects; a Cloud that answers asleep is woken when [wanted], else left asleep until someone wants it (null: try
     * again). A deleted Cloud stops the loop.
     */
    private suspend fun open(extra: List<Route>): Connected? {
        val connector = Connector(saved.place, saved.token, saved.relay)
        val first = try { return connector.connect(extra) } catch (e: CancellationException) { throw e } catch (e: Exception) { e }
        val link = saved.instabox
        val instaboxPage = (first.power as? Power.Waking)?.providerPaused == true
        if (link != null && (first.power == null || instaboxPage) && !(first is HttpError && first.status in 400..499)) return viaInstaBox(link, connector, extra, first)
        val owned = account?.owns() == true
        when (val power = first.power) {
            null -> when {
                !owned || (first is HttpError && first.status < 500) -> throw first
                !wanted() -> if (account?.sleeping() == true) { asleep(); return null } else throw first
            }
            Power.Gone -> gone()
            is Power.Limited -> { limited(power.retryAfterMs); return null }
            Power.Asleep -> if (!wanted()) { asleep(); return null }
            is Power.Waking -> Unit
        }
        val outcome = CloudWake.untilReady(
            open = { connector.connect(extra) },
            wake = { wakeEverywhere(connector, extra, owned) },
            stage = { stage -> _state.update { it.copy(link = Link.Waking(stage)) } },
        )
        return when (outcome) {
            is WakeOutcome.Ready -> outcome.connected
            is WakeOutcome.Limited -> { limited(outcome.retryAfterMs); null }
            WakeOutcome.Gone -> gone()
            is WakeOutcome.Failed -> throw outcome.reason
        }
    }

    /**
     * The workspace runs on its owner's own InstaBox machine, which InstaBox pauses when idle; nothing reaches dusk bot on a
     * paused machine, and its address does not wake it. InstaBox says whether it sleeps; a sleeping one is shown asleep until
     * someone wants it, then resumed through InstaBox's API with the owner's key and opened once dusk bot answers again.
     */
    private suspend fun viaInstaBox(link: InstaBoxLink, connector: Connector, extra: List<Route>, first: Exception): Connected? {
        machineRefused?.let { throw InstaBoxError(0, "not_asked", it) }
        val machine = try {
            instabox.machine(link.key, link.machineId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InstaBoxError) {
            log.add("Can't reach the workspace (${MachineWake.brief(first)}); InstaBox answered ${e.status} ${e.code}")
            if (e.problem.needsOwner) { machineRefused = e.problem; throw e }
            throw first
        } catch (e: Exception) {
            log.add("Can't reach the workspace (${MachineWake.brief(first)}) or InstaBox (${e.javaClass.simpleName})")
            throw first
        }
        log.add("Can't reach the workspace (${MachineWake.brief(first)}); InstaBox says the machine is ${machine.word}${if (machine.word == "running" && !machine.ready) ", not ready" else ""}")
        val held = System.currentTimeMillis() < wakeHeldUntil && queued.isEmpty()
        when (machine.state) {
            MachineState.Running -> throw first
            MachineState.Failed -> throw InstaBoxError(200, "machine_${machine.word}", InstaBoxProblem.NotFound)
            MachineState.Asleep, MachineState.Stopping -> if (!wanted() || held) { asleep(); return null }
            MachineState.Starting -> Unit
        }
        val woke = MachineWake.untilReady(
            read = { instabox.machine(link.key, link.machineId) },
            start = { m, key -> instabox.start(link.key, m, key) },
            open = { connector.connect(extra) },
            stage = { stage -> _state.update { it.copy(link = Link.Waking(stage)) } },
            notes = { log.add(it) },
        )
        return when (woke) {
            is Woke.Ready -> woke.value
            is Woke.Failed -> {
                val problem = (woke.reason as? InstaBoxError)?.problem
                if (problem?.needsOwner == true) machineRefused = problem
                wakeHeldUntil = System.currentTimeMillis() + WAKE_HOLD_MS
                wantWake = false
                throw woke.reason
            }
        }
    }

    /**
     * The edge wakes a home for a credentialed request; the account service wakes the account's own Cloud from its control
     * plane, whichever route the phone can reach. A Cloud the account owns is asked both ways, so a route that cannot reach
     * the edge (only the relay, a dead tunnel) still wakes it; either one alone is enough.
     */
    private suspend fun wakeEverywhere(connector: Connector, extra: List<Route>, owned: Boolean) {
        val paused = (connector.lastPower as? Power.Waking)?.providerPaused == true
        val viaAccount = owned && account?.wake(paused) == true
        try {
            connector.wake(extra)
        } catch (e: CancellationException) {
            if (!viaAccount || e !is kotlinx.coroutines.TimeoutCancellationException) throw e
        } catch (e: Exception) {
            if (!viaAccount || e.power != null) throw e
        }
    }

    private suspend fun asleep() {
        client?.transport?.close()
        client = null
        _state.update { it.copy(link = Link.Asleep) }
        retryNow.receive()
    }

    private suspend fun limited(waitMs: Long) {
        _state.update { it.copy(link = Link.Limited(System.currentTimeMillis() + waitMs)) }
        select<Unit> {
            retryNow.onReceive { }
            onTimeout(waitMs) { }
        }
    }

    private suspend fun gone(): Nothing {
        _state.update { it.copy(link = Link.Gone) }
        throw Stopped()
    }

    private fun describe(e: Throwable): String = when (e) {
        is InstaBoxError -> if (e.problem.needsOwner) "${e.problem.says}. Check InstaBox wake in Settings, Workspaces." else e.problem.says
        is HttpError -> "The workspace answered ${e.status}"
        is java.net.UnknownHostException, is java.net.ConnectException -> "Can't reach ${saved.shown}"
        is java.net.SocketTimeoutException, is kotlinx.coroutines.TimeoutCancellationException -> "${saved.shown} isn't answering"
        else -> e.message?.takeIf { it.length < 80 } ?: "Connection lost"
    }

    private suspend fun offline(reason: String, attempt: Int) {
        client?.transport?.close()
        client = null
        if (poweredOff) {
            poweredOff = false
            return
        }
        val wait = Connector.backoff(attempt)
        log.add("Offline: $reason. Next try in ${wait / 1_000} s")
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
        route = connected.route
        poweredOff = false
        val previous = _state.value.bots.associateBy { it.id }
        heard = true
        _state.update {
            it.copy(
                link = Link.Syncing,
                loaded = true,
                bots = connected.snapshot.bots.map { bot -> keepTranscript(bot, previous[bot.id]) },
                rooms = connected.snapshot.rooms,
                sections = connected.snapshot.sections,
            ).withQueued()
        }
    }

    /** A fresh snapshot knows nothing of messages still waiting to go: show them again at the end of their threads. */
    private fun WorkspaceState.withQueued(): WorkspaceState = queued.fold(this) { s, item -> s.withMessage(item.threadId, local(item)) }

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
                    _state.update { it.copy(bots = snapshot.bots.map { b -> keepTranscript(b, previous[b.id]) }, rooms = snapshot.rooms, sections = snapshot.sections).withQueued() }
                }
                _state.update { it.copy(link = Link.Online(route)) }
                scope.launch { flush() }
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
                _notices.tryEmit(Notice(n.str("title") ?: saved.shown, n.str("body") ?: n.str("text").orEmpty(), n.str("botId"), n.str("threadId")))
            }
            is Frame.PowerOff -> poweredOff = true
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

    private fun need(): WorkspaceClient = client ?: throw IllegalStateException("${saved.shown} isn't connected")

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

    private fun local(item: Outgoing) = Message(
        id = "$LOCAL${item.sendId}", role = "user", kind = "text", at = item.at, text = item.text,
        parentId = null, sendId = item.sendId, from = null, tool = null, card = null, attachments = emptyList(),
        raw = JsonObject(mapOf("pending" to JsonPrimitive(true))),
    )

    /**
     * Shows the message at once and queues it; it goes as soon as the workspace is live, waking a sleeping Cloud for it,
     * and goes once however many times the connection drops on the way.
     */
    fun send(
        botId: String?,
        roomId: String?,
        threadId: String,
        text: String,
        replyToId: String? = null,
        sendId: String = UUID.randomUUID().toString(),
        mentions: List<String> = emptyList(),
    ) {
        val item = Outgoing(botId, roomId, threadId, text, replyToId, sendId, System.currentTimeMillis(), mentions)
        _state.update { it.withMessage(threadId, local(item)).copy(failedSends = it.failedSends - sendId) }
        scope.launch {
            sending.withLock {
                queue { add(item) }
                runCatching { store?.saveOutbox(outbox) }
            }
            when (_state.value.link) {
                is Link.Online -> flush()
                Link.Asleep, is Link.Limited, is Link.Offline -> wake()
                else -> Unit
            }
        }
    }

    private suspend fun flush() {
        val done = sending.withLock {
            val client = client ?: return
            val drained = outbox.flush(
                send = { client.send(it.botId, it.roomId, it.threadId, it.text, it.replyToId, mentions = it.mentions, sendId = it.sendId) },
                report = { result ->
                    if (result is Flushed.Refused) {
                        _state.update { it.copy(failedSends = it.failedSends + result.item.sendId) }
                        report(result.reason)
                    }
                },
            )
            queued = outbox.items
            runCatching { store?.saveOutbox(outbox) }
            drained
        }
        if (!done && _state.value.link is Link.Online) scope.launch {
            delay(5_000)
            if (_state.value.link is Link.Online) flush()
        }
    }

    fun discardFailed(threadId: String, sendId: String) {
        scope.launch { sending.withLock { queue { remove(sendId) }; runCatching { store?.saveOutbox(outbox) } } }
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

    /** Shows [botIds] in this order at once and saves it for every client; a refusal puts the old order back. */
    fun reorder(botIds: List<String>) {
        val before = _state.value.bots
        val order = reordered(before.map { it.id }, botIds)
        if (order == before.map { it.id }) return
        val byId = before.associateBy { it.id }
        _state.update { s -> s.copy(bots = order.mapNotNull { byId[it] } + s.bots.filter { it.id !in byId }) }
        scope.launch {
            try { need().orderBots(botIds) } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { s -> s.copy(bots = before.mapNotNull { b -> s.bots.firstOrNull { it.id == b.id } } + s.bots.filter { b -> before.none { it.id == b.id } }) }
                report(e)
            }
        }
    }

    suspend fun createRoom(name: String, memberIds: List<String>, responder: Responder): Room? {
        val room = need().createRoom(name, memberIds, responder) ?: return null
        _state.update { s -> if (s.rooms.any { it.id == room.id }) s else s.copy(rooms = s.rooms + room) }
        return room
    }

    fun patchRoom(roomId: String, name: String? = null, memberIds: List<String>? = null, responder: Responder? = null) = act { client ->
        val room = client.patchRoom(roomId, name, memberIds, responder) ?: return@act
        _state.update { s -> s.copy(rooms = s.rooms.map { if (it.id == roomId) Room.from(room.raw, it) ?: it else it }) }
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
        const val WAKE_HOLD_MS = 5 * 60_000L
    }
}
