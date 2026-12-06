package bot.dusk.nativeapp.data

import bot.dusk.nativeapp.protocol.Outbox
import bot.dusk.nativeapp.protocol.Outgoing
import bot.dusk.nativeapp.protocol.Place
import bot.dusk.nativeapp.protocol.Snapshot
import bot.dusk.nativeapp.protocol.WireJson
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * A Cloud home behind its edge: asleep, reads are answered "asleep" and wake nothing;
 * a credentialed POST starts the machine and is held until it answers. Awake, it serves the snapshot, an event stream that
 * says hello, and messages it keeps once per sendId.
 */
private class FakeCloud {
    val awake = AtomicBoolean(false)
    val wakes = AtomicInteger(0)
    val requests = AtomicInteger(0)
    val helloSent = AtomicBoolean(false)
    val taken = Collections.synchronizedMap(linkedMapOf<String, String>())
    val posts = Collections.synchronizedList(mutableListOf<String>())
    val loseFirstAnswer = Collections.synchronizedSet(mutableSetOf<String>())
    private val closing = CountDownLatch(1)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/") { handle(it) }
        start()
    }
    val origin get() = "http://127.0.0.1:${server.address.port}"

    private fun HttpExchange.answer(status: Int, body: String, vararg headers: Pair<String, String>) {
        headers.forEach { (k, v) -> responseHeaders.add(k, v) }
        val bytes = body.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun handle(x: HttpExchange) {
        requests.incrementAndGet()
        val path = x.requestURI.path
        val json = "content-type" to "application/json"
        when {
            x.requestHeaders.getFirst("Authorization") != "Bearer test-token" -> x.answer(401, "{\"error\":\"unauthorized\"}", json)
            !awake.get() && x.requestMethod == "POST" && x.requestHeaders.getFirst("x-dusk-background") != "1" -> {
                wakes.incrementAndGet()
                Thread.sleep(1_200)
                awake.set(true)
                x.answer(200, "{\"ok\":true}", json)
            }
            !awake.get() -> x.answer(503, "This dusk bot is asleep. It wakes when someone uses it.", "x-dusk-cloud-power" to "asleep", "retry-after" to "5", "content-type" to "text/plain")
            path == "/api/bots" -> x.answer(200, "{\"bots\":[{\"id\":\"b\",\"name\":\"Nova\",\"threadId\":\"t\",\"messages\":[]}],\"groups\":[],\"sections\":[],\"cursor\":\"1\"}", json)
            path == "/api/mobile/routes" -> x.answer(200, "{\"https\":[],\"companion\":[]}", json)
            path == "/api/events" -> {
                x.responseHeaders.add("content-type", "text/event-stream")
                x.sendResponseHeaders(200, 0)
                helloSent.set(true)
                x.responseBody.write("data: {\"kind\":\"hello\",\"cursor\":\"1\",\"resumed\":true}\n\n".toByteArray())
                x.responseBody.flush()
                closing.await()
                runCatching { x.responseBody.close() }
            }
            path == "/api/bots/b/messages" && x.requestMethod == "POST" -> {
                val body = WireJson.parseToJsonElement(x.requestBody.readBytes().decodeToString()).jsonObject
                val sendId = body["sendId"].toString().trim('"')
                posts += sendId
                taken.putIfAbsent(sendId, body["text"].toString().trim('"'))
                if (loseFirstAnswer.remove(sendId)) x.answer(500, "lost", "content-type" to "text/plain")
                else x.answer(200, "{\"ok\":true}", json)
            }
            else -> x.answer(200, "{}", json)
        }
    }

    fun close() {
        closing.countDown()
        server.stop(0)
        (server.executor as java.util.concurrent.ExecutorService).shutdownNow()
    }
}

private class MemoryStore(var kept: Snapshot? = null, var waiting: List<Outgoing> = emptyList()) : PlaceStore {
    override suspend fun snapshot() = kept
    override suspend fun saveSnapshot(snapshot: Snapshot) { kept = snapshot }
    override suspend fun outbox() = Outbox(waiting)
    override suspend fun saveOutbox(outbox: Outbox) { waiting = outbox.items }
    override suspend fun clear() { kept = null; waiting = emptyList() }
}

class WorkspaceWakeTest {
    private val cloud = FakeCloud()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun close() {
        scope.cancel()
        cloud.close()
    }

    private fun place() = SavedPlace(
        Place(id = "p", environmentId = "e", label = "Cloud", kind = "vps", transport = "https", origin = cloud.origin, addedAt = 0),
        "test-token",
    )

    private fun workspace(store: PlaceStore, foreground: Boolean, wakeOnOpen: AtomicBoolean = AtomicBoolean(true)) =
        Workspace(scope, place(), store, wakeOnOpen = { wakeOnOpen.get() }, foreground = { foreground }) {}

    /** Fails if the workspace ever says it is live before the event stream has answered. */
    private fun watchOnline(ws: Workspace) = scope.launch(Dispatchers.Unconfined) {
        ws.state.collect { if (it.link is Link.Online) assertTrue("live only after hello", cloud.helloSent.get()) }
    }

    private suspend fun Workspace.until(what: String, test: (WorkspaceState) -> Boolean) =
        try { withTimeout(15_000) { state.first(test) } } catch (e: Exception) { throw AssertionError("never $what; last ${state.value.link}", e) }

    @Test fun aSleepingCloudSleepsUntilAMessageWakesItAndTheMessageGoesOnce() = runBlocking<Unit> {
        val store = MemoryStore()
        val ws = workspace(store, foreground = false)
        watchOnline(ws)
        ws.start()
        ws.until("asleep") { it.link == Link.Asleep }
        assertEquals("one read found it asleep", 1, cloud.requests.get())
        val seen = cloud.requests.get()
        delay(1_500)
        assertEquals("nothing polls a sleeping Cloud", seen, cloud.requests.get())
        assertEquals(0, cloud.wakes.get())

        ws.send("b", null, "t", "hello", sendId = "s1")
        assertTrue("the message shows at once", ws.state.value.bots.isEmpty() || ws.state.value.bots.first().messages.orEmpty().any { it.sendId == "s1" })
        ws.until("woken") { it.link is Link.Waking }
        ws.until("online") { it.link is Link.Online }
        withTimeout(15_000) { while ("s1" !in cloud.taken || store.waiting.isNotEmpty()) delay(100) }
        delay(300)
        assertEquals(1, cloud.wakes.get())
        assertEquals(listOf("s1"), cloud.posts.toList())
        assertTrue("the queue is written down empty", store.waiting.isEmpty())
        ws.stop()
    }

    @Test fun keptChatsShowBeforeTheCloudWakesAndAQueuedMessageGoesOnceAcrossALostAnswer() = runBlocking<Unit> {
        val kept = Snapshot.from(WireJson.parseToJsonElement("{\"bots\":[{\"id\":\"b\",\"name\":\"Nova\",\"threadId\":\"t\",\"messages\":[{\"id\":\"m1\",\"role\":\"assistant\",\"text\":\"hi\",\"at\":1}]}],\"groups\":[],\"sections\":[]}").jsonObject)
        val store = MemoryStore(kept, listOf(Outgoing("b", null, "t", "from last time", null, "s2", 2)))
        cloud.loseFirstAnswer += "s2"
        val ws = workspace(store, foreground = false)
        watchOnline(ws)
        ws.start()
        val shown = ws.until("restored") { it.loaded }
        assertFalse(shown.link is Link.Online)
        assertEquals(listOf("m1", "${Workspace.LOCAL}s2"), shown.bots.single().messages!!.map { it.id })
        ws.until("online") { it.link is Link.Online }
        assertEquals("a queued message wakes the Cloud", 1, cloud.wakes.get())
        withTimeout(15_000) { while (store.waiting.isNotEmpty()) delay(100) }
        assertEquals("tried again after the lost answer", listOf("s2", "s2"), cloud.posts.toList())
        assertEquals(mapOf("s2" to "from last time"), cloud.taken.toMap())
        ws.stop()
    }

    @Test fun openingTheAppWakesOnlyWhenThePersonAllowsIt() = runBlocking<Unit> {
        val allowed = AtomicBoolean(false)
        val ws = workspace(MemoryStore(), foreground = true, wakeOnOpen = allowed)
        ws.start()
        ws.until("asleep") { it.link == Link.Asleep }
        ws.nudge(networkChanged = false)
        delay(1_000)
        assertEquals(0, cloud.wakes.get())
        allowed.set(true)
        ws.nudge(networkChanged = false)
        ws.until("online") { it.link is Link.Online }
        assertEquals(1, cloud.wakes.get())
        ws.stop()
    }
}
