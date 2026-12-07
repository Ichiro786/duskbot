package bot.dusk.nativeapp.data

import android.graphics.BitmapFactory
import android.util.Log
import bot.dusk.nativeapp.BuildConfig
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import bot.dusk.nativeapp.protocol.BrowserDialog
import bot.dusk.nativeapp.protocol.BrowserInput
import bot.dusk.nativeapp.protocol.BrowserTab
import bot.dusk.nativeapp.protocol.Controller
import bot.dusk.nativeapp.protocol.HttpError
import bot.dusk.nativeapp.protocol.LIVE_RETRY_SECONDS
import bot.dusk.nativeapp.protocol.LiveEvent
import bot.dusk.nativeapp.protocol.START_PAGE
import bot.dusk.nativeapp.protocol.blankPage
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.coroutineScope

sealed interface LiveStatus {
    data object Connecting : LiveStatus
    data object Starting : LiveStatus
    data object Live : LiveStatus
    data class Retrying(val inSeconds: Int, val reason: String?) : LiveStatus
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
    val fill: Boolean = true,
) {
    val activeTab: BrowserTab? get() = tabs.firstOrNull { it.active } ?: tabs.firstOrNull()

    /**
     * Where the tab in front is. The workspace's `url` event follows every navigation of that tab, a link or a form in
     * the page included; its tab list is sent again only when tabs or titles change, so its address can be a page behind.
     */
    val address: String get() = url.ifBlank { activeTab?.url.orEmpty() }

    fun withTabs(next: List<BrowserTab>): LiveView {
        val front = next.firstOrNull { it.active } ?: next.firstOrNull()
        return if (front?.id == activeTab?.id) copy(tabs = next) else copy(tabs = next, url = front?.url.orEmpty())
    }

    /** Only a live view that shows the page and that this phone drives is in the person's hands. */
    val usable: Boolean get() = status == LiveStatus.Live && frame != null && controller == Controller.You

    companion object {
        /** The page size the phone app asks for (src/mobile/PhoneBrowserTakeover.tsx DESKTOP_VIEWPORT). */
        val DESKTOP = 1280 to 800
    }
}

/**
 * One bot's browser, live: frames in over `/browser/live`, each acknowledged, the person's input out over
 * `/browser/action` in order, moves coalesced. After a drop it reconnects 1, 2, 4, 8 and 15 s later, asking for the hold it
 * had, and never replays input queued before the drop. [start] again after [Stopped][LiveStatus.Stopped] tries afresh.
 * The page takes the shape of the panel it is shown in ([fit]), and a browser with only blank tabs opens [START_PAGE] once
 * this phone drives it, as the phone app does.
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
    private val queue = mutableListOf<JsonObject>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val panel = MutableStateFlow<Pair<Int, Int>?>(null)
    private var sizing: Job? = null
    @Volatile private var opened = false
    @Volatile private var wantsControl = true

    /** The size, in dp, the page is shown in; the page follows it while this phone may set it. */
    fun fit(width: Int, height: Int) {
        if (width < 100 || height < 100) return
        if (panel.value == (width to height)) return
        panel.value = width to height
        resize()
    }

    /** Fill: the page takes the panel's shape. Off: the desktop page the phone app shows, letterboxed. */
    fun fill(on: Boolean) {
        if (_view.value.fill == on) return
        _view.update { it.copy(fill = on) }
        resize()
    }

    private fun wanted(): Pair<Int, Int> = if (_view.value.fill) panel.value ?: LiveView.DESKTOP else LiveView.DESKTOP

    private fun resize() {
        val id = viewerId ?: return
        val client = workspace.client ?: return
        if (_view.value.controller == Controller.Agent || _view.value.controller == Controller.AnotherViewer) return
        sizing?.cancel()
        sizing = scope.launch {
            delay(250)
            val (w, h) = wanted()
            val sent = runCatching { client.browserAction(botId, id, BrowserInput.resize(w, h)) }
            if (BuildConfig.DEBUG) Log.i(LOG_TAG, "${if (sent.isSuccess) "sent" else "refused"} resize to ${w}x$h")
        }
    }

    private fun openStartPage() {
        val view = _view.value
        if (opened || view.controller != Controller.You || viewerId == null) return
        if (view.tabs.any { !blankPage(it.url) }) { opened = true; return }
        if (view.tabs.isEmpty() && view.url.isNotEmpty() && !blankPage(view.url)) { opened = true; return }
        opened = true
        input(if (view.tabs.isEmpty()) BrowserInput.newTab(START_PAGE) else BrowserInput.navigate(START_PAGE))
    }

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
            synchronized(queue) { queue.clear() }
            _view.update { it.copy(controller = Controller.Unclaimed, dialog = null) }
            if (ended.asleep) { _view.update { it.copy(status = LiveStatus.Asleep) }; return }
            if (!ended.retryable) { _view.update { it.copy(status = LiveStatus.Stopped(ended.reason ?: "The browser closed")) }; return }
            if (ended.heard) attempt = 0
            if (attempt >= LIVE_RETRY_SECONDS.size) {
                _view.update { it.copy(status = LiveStatus.Stopped(ended.reason ?: "Lost the connection to the browser")) }
                return
            }
            val wait = LIVE_RETRY_SECONDS[attempt++]
            for (left in wait downTo 1) {
                _view.update { it.copy(status = LiveStatus.Retrying(left, ended.reason)) }
                delay(1_000)
            }
        }
    }

    private class Ended(val retryable: Boolean, val reason: String?, val asleep: Boolean = false, val heard: Boolean = false)

    private suspend fun listen(): Ended {
        val client = workspace.client ?: return Ended(true, "${workspace.saved.shown} isn't connected")
        withTimeoutOrNull(1_500) { panel.filterNotNull().first() }
        val (width, height) = wanted()
        _view.update { if (it.frame == null) it.copy(page = width to height) else it }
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
                            claim()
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
                        is LiveEvent.Tabs -> {
                            _view.update { it.withTabs(event.tabs) }
                            if (event.tabs.any { !blankPage(it.url) }) opened = true
                            openStartPage()
                        }
                        is LiveEvent.Url -> _view.update { it.copy(url = event.url) }
                        is LiveEvent.Clipboard -> _clipboard.tryEmit(event.text)
                        is LiveEvent.Viewport -> _view.update { if (it.frame == null) it.copy(page = event.width to event.height) else it }
                        is LiveEvent.Control -> {
                            val before = _view.value.controller
                            _view.update { it.copy(controller = event.controller, dialog = event.dialog) }
                            if (event.controller == Controller.Unclaimed && before != Controller.Unclaimed) claim()
                            if (event.controller == Controller.You && before != Controller.You) {
                                openStartPage()
                                resize()
                            }
                        }
                        is LiveEvent.Failed -> {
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

    /** Asks for control, and keeps asking for it after a reconnect until [handBack]. */
    fun take() {
        wantsControl = true
        claim()
    }

    /** Takes a browser nobody else drives, as the phone app does when the view opens, unless the person handed it back. */
    private fun claim() {
        val id = viewerId ?: return
        val client = workspace.client ?: return
        if (!wantsControl || _view.value.controller == Controller.AnotherViewer) return
        scope.launch {
            try { client.browserAction(botId, id, BrowserInput.simple("take")) } catch (e: CancellationException) { throw e } catch (e: Exception) { _notices.tryEmit(reason(e)) }
        }
    }

    fun handBack() {
        wantsControl = false
        val id = viewerId ?: return
        val client = workspace.client ?: return
        scope.launch { runCatching { client.browserAction(botId, id, BrowserInput.simple("release")) } }
    }

    /** Queues input for the page; only once this phone drives, so a tap never lands while the bot is mid-step. */
    fun input(body: JsonObject): Boolean {
        if (viewerId == null) return false
        if (_view.value.controller != Controller.You && body.str("type") !in setOf("dialog", "restart")) {
            if (BuildConfig.DEBUG) Log.i(LOG_TAG, "held back ${BrowserInput.describe(body)}: ${_view.value.controller}")
            _notices.tryEmit(if (_view.value.controller == Controller.AnotherViewer) "Someone else is using this browser" else "Take control to use the page")
            return false
        }
        synchronized(queue) { BrowserInput.coalesce(queue, body) }
        wake.trySend(Unit)
        return true
    }

    /** Queues each in turn; false, and nothing more queued, once one is refused. */
    fun inputs(bodies: List<JsonObject>): Boolean = bodies.all(::input)

    private suspend fun drain() {
        for (signal in wake) {
            while (true) {
                val id = viewerId ?: break
                val next = synchronized(queue) { BrowserInput.take(queue, batch) } ?: break
                val client = workspace.client ?: break
                try {
                    val reply = client.browserAction(botId, id, next)
                    val notice = reply?.str("notice")?.takeIf { it.isNotEmpty() }
                    if (BuildConfig.DEBUG) Log.i(LOG_TAG, "sent ${BrowserInput.describe(next)}${notice?.let { ": $it" }.orEmpty()}")
                    notice?.let { _notices.tryEmit(it) }
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    if (BuildConfig.DEBUG) Log.i(LOG_TAG, "refused ${BrowserInput.describe(next)}: ${e.javaClass.simpleName} ${(e as? HttpError)?.status ?: ""}")
                    _notices.tryEmit(reason(e))
                    synchronized(queue) { queue.clear() }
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
        private const val LOG_TAG = "bot.dusk.browser"
    }
}
