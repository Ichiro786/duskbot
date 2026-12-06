package bot.dusk.nativeapp.data

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import bot.dusk.nativeapp.protocol.BrowserDialog
import bot.dusk.nativeapp.protocol.BrowserInput
import bot.dusk.nativeapp.protocol.BrowserTab
import bot.dusk.nativeapp.protocol.Controller
import bot.dusk.nativeapp.protocol.HttpError
import bot.dusk.nativeapp.protocol.LIVE_RETRY_SECONDS
import bot.dusk.nativeapp.protocol.LiveEvent
import bot.dusk.nativeapp.protocol.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.coroutineScope

sealed interface LiveStatus {
    data object Connecting : LiveStatus
    data object Starting : LiveStatus
    data object Live : LiveStatus
    data class Retrying(val inSeconds: Int) : LiveStatus
    data object Asleep : LiveStatus
    data class Stopped(val reason: String) : LiveStatus
}

data class LiveView(
    val status: LiveStatus = LiveStatus.Connecting,
    val frame: ImageBitmap? = null,
    val page: Pair<Int, Int> = DESKTOP,
    val controller: Controller = Controller.Unclaimed,
    val dialog: BrowserDialog? = null,
    val url: String = "",
    val tabs: List<BrowserTab> = emptyList(),
) {
    companion object {
        /** The page size the phone app asks for (src/mobile/PhoneBrowserTakeover.tsx DESKTOP_VIEWPORT). */
        val DESKTOP = 1280 to 800
    }
}

/**
 * One bot's browser, live: frames in over `/browser/live`, each acknowledged, the person's input out over
 * `/browser/action` in order, moves coalesced. After a drop it reconnects 1, 2, 4, 8 and 15 s later, asking for the hold it
 * had, and never replays input queued before the drop. [start] again after [Stopped][LiveStatus.Stopped] tries afresh.
 */
class BrowserSession(private val scope: CoroutineScope, private val workspace: Workspace, val botId: String, private val threadId: String?) {
    private val _view = MutableStateFlow(LiveView())
    val view: StateFlow<LiveView> = _view
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices: SharedFlow<String> = _notices
    private val _clipboard = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val clipboard: SharedFlow<String> = _clipboard

    private var job: Job? = null
    private var sender: Job? = null
    @Volatile private var viewerId: String? = null
    private var resume: String? = null
    @Volatile private var batch = 1
    @Volatile private var heardAt = 0L
    private val lock = Mutex()
    private val queue = mutableListOf<JsonObject>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
        if (sender?.isActive != true) sender = scope.launch { drain() }
    }

    /** Leaves the browser to the bot: hands control back first when this phone held it. */
    fun stop() {
        val id = viewerId
        if (id != null && _view.value.controller == Controller.You) {
            workspace.client?.let { client -> scope.launch { runCatching { client.browserAction(botId, id, BrowserInput.simple("release")) } } }
        }
        job?.cancel(); job = null
        viewerId = null
    }

    private suspend fun run() {
        var attempt = 0
        while (scope.isActive) {
            _view.update { it.copy(status = if (attempt == 0) LiveStatus.Connecting else it.status) }
            val ended = try { listen() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Ended(true, (e as? HttpError)?.let { "The workspace answered ${it.status}" } ?: e.message)
            }
            viewerId = null
            lock.withLock { queue.clear() }
            if (ended.asleep) { _view.update { it.copy(status = LiveStatus.Asleep) }; return }
            if (!ended.retryable) { _view.update { it.copy(status = LiveStatus.Stopped(ended.reason ?: "The browser closed")) }; return }
            if (ended.heard) attempt = 0
            if (attempt >= LIVE_RETRY_SECONDS.size) {
                _view.update { it.copy(status = LiveStatus.Stopped(ended.reason ?: "Lost the connection to the browser")) }
                return
            }
            val wait = LIVE_RETRY_SECONDS[attempt++]
            for (left in wait downTo 1) {
                _view.update { it.copy(status = LiveStatus.Retrying(left)) }
                delay(1_000)
            }
        }
    }

    private class Ended(val retryable: Boolean, val reason: String?, val asleep: Boolean = false, val heard: Boolean = false)

    private suspend fun listen(): Ended {
        val client = workspace.client ?: return Ended(true, "${workspace.saved.place.label} isn't connected")
        val (width, height) = LiveView.DESKTOP
        var heard = false
        var result = Ended(true, null)
        heardAt = System.currentTimeMillis()
        coroutineScope {
            val stream = launch {
                client.browserLive(botId, width, height, resume, threadId).collect { event ->
                    heardAt = System.currentTimeMillis()
                    when (event) {
                        LiveEvent.Waiting -> _view.update { it.copy(status = LiveStatus.Starting) }
                        is LiveEvent.Ready -> {
                            viewerId = event.viewerId
                            resume = event.viewerId
                            batch = event.inputBatch
                            heard = true
                            _view.update { it.copy(status = LiveStatus.Live) }
                            take()
                        }
                        LiveEvent.Heartbeat -> heard = true
                        is LiveEvent.Frame -> {
                            val id = viewerId ?: return@collect
                            val image = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(event.jpeg, 0, event.jpeg.size)?.asImageBitmap() }
                            val w = event.deviceWidth ?: 0
                            val h = event.deviceHeight ?: 0
                            if (image != null) _view.update { it.copy(frame = image, page = if (w > 0 && h > 0) w to h else it.page, status = LiveStatus.Live) }
                            scope.launch { runCatching { client.browserAction(botId, id, ack(event.seq)) } }
                        }
                        is LiveEvent.Tabs -> _view.update { it.copy(tabs = event.tabs) }
                        is LiveEvent.Url -> _view.update { it.copy(url = event.url) }
                        is LiveEvent.Clipboard -> _clipboard.tryEmit(event.text)
                        is LiveEvent.Viewport -> _view.update { if (it.frame == null) it.copy(page = event.width to event.height) else it }
                        is LiveEvent.Control -> {
                            val before = _view.value.controller
                            _view.update { it.copy(controller = event.controller, dialog = event.dialog) }
                            if (event.controller == Controller.Unclaimed && before != Controller.Unclaimed) take()
                        }
                        is LiveEvent.Failed -> {
                            event.message?.let { if (event.retryable && !event.asleep) _notices.tryEmit(it) }
                            result = Ended(event.retryable, event.message, event.asleep, heard)
                        }
                    }
                }
            }
            val watchdog = launch {
                while (true) {
                    delay(2_000)
                    if (System.currentTimeMillis() - heardAt > SILENCE_MS) {
                        result = Ended(true, "The browser went quiet", heard = heard)
                        stream.cancel()
                        return@launch
                    }
                }
            }
            stream.join()
            watchdog.cancel()
        }
        return if (result.reason == null && !result.asleep) Ended(true, null, heard = heard) else result
    }

    private fun ack(seq: Long): JsonObject = buildJsonObject { put("type", "ack"); put("seq", seq) }

    /** Asks for control, as the phone app does whenever the view opens on a browser nobody drives. */
    fun take() {
        val id = viewerId ?: return
        val client = workspace.client ?: return
        if (_view.value.controller == Controller.AnotherViewer) return
        scope.launch {
            try { client.browserAction(botId, id, BrowserInput.simple("take")) } catch (e: CancellationException) { throw e } catch (e: Exception) { _notices.tryEmit(reason(e)) }
        }
    }

    fun handBack() {
        val id = viewerId ?: return
        val client = workspace.client ?: return
        scope.launch { runCatching { client.browserAction(botId, id, BrowserInput.simple("release")) } }
    }

    /** Queues input for the page; only once this phone drives, so a tap never lands while the bot is mid-step. */
    fun input(body: JsonObject): Boolean {
        if (viewerId == null) return false
        if (_view.value.controller != Controller.You && body.str("type") !in setOf("dialog", "restart")) {
            _notices.tryEmit(if (_view.value.controller == Controller.AnotherViewer) "Someone else is using this browser" else "Take control to use the page")
            return false
        }
        scope.launch {
            lock.withLock { BrowserInput.coalesce(queue, body) }
            wake.trySend(Unit)
        }
        return true
    }

    fun inputs(bodies: List<JsonObject>) = bodies.forEach(::input)

    private suspend fun drain() {
        for (signal in wake) {
            while (true) {
                val id = viewerId ?: break
                val next = lock.withLock { BrowserInput.take(queue, batch) } ?: break
                val client = workspace.client ?: break
                try {
                    val reply = client.browserAction(botId, id, next)
                    reply?.str("notice")?.takeIf { it.isNotEmpty() }?.let { _notices.tryEmit(it) }
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    _notices.tryEmit(reason(e))
                    lock.withLock { queue.clear() }
                    break
                }
            }
        }
    }

    private fun reason(e: Exception) = when (e) {
        is HttpError -> (e.answer as? JsonObject)?.str("error") ?: "The browser refused (${e.status})"
        else -> e.message ?: "The browser didn't answer"
    }

    companion object {
        const val SILENCE_MS = 25_000L
    }
}
