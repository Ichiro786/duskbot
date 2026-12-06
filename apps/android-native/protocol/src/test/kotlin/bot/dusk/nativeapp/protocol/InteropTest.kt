package bot.dusk.nativeapp.protocol

import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import java.io.File
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Against `tools/phone-fixture.ts`, an isolated workspace: run with `-Ddusk.fixture=<its json>`. */
class InteropTest {
    private val fixture: JsonObject? = System.getProperty("dusk.fixture")?.takeIf { it.isNotEmpty() }?.let { WireJson.parseToJsonElement(File(it).readText()).jsonObject }
    private val device = DeviceInfo("Interop test phone", "native-test", UUID.randomUUID().toString())

    /** The companion link redeems once; every test that needs it shares the phone it paired. */
    private suspend fun companion(f: JsonObject): Paired = paired ?: run {
        val payload = assertNotNull(Links.parseMobileLink(f.str("companionLink")!!))
        val local = payload.copy(via = payload.via.filterIsInstance<Route.Local>())
        assertTrue(local.via.isNotEmpty())
        Pairing.redeem(local, UUID.randomUUID().toString(), device, null).also { paired = it }
    }

    companion object {
        private var paired: Paired? = null
    }

    private suspend fun chat(connected: Connected, botId: String, label: String) {
        val bot = assertNotNull(connected.snapshot.bots.firstOrNull { it.id == botId }, "the fixture's bot is listed")
        val client = connected.client
        val text = "hello from the native $label phone"
        val reply = kotlinx.coroutines.coroutineScope {
            val hello = kotlinx.coroutines.CompletableDeferred<Unit>()
            val heard = async {
                client.events(connected.snapshot.cursor).mapNotNull { (_, frame) ->
                    if (frame is Frame.Hello) hello.complete(Unit)
                    (frame as? Frame.MessageAdded)?.takeIf { it.threadId == bot.threadId && !it.message.isUser && it.message.text.isNotEmpty() && it.message.kind != "activity" }
                }.first()
            }
            withTimeout(15_000) { hello.await() }
            client.send(bot.id, null, bot.threadId, text)
            withTimeout(60_000) { heard.await() }
        }
        assertTrue(reply.message.text.isNotEmpty())
        val upload = client.upload("native-note.txt", "text/plain", ByteArray(200_000) { (it % 26 + 97).toByte() })
        assertTrue(upload.path.isNotEmpty(), "upload saved")
        val hits = client.search("native $label")
        assertTrue(hits.isNotEmpty(), "search finds the sent message")
    }

    @Test fun companionRoute() = runBlocking {
        val f = fixture
        assumeTrue("no fixture", f != null)
        val paired = companion(f!!)
        assertEquals("companion", paired.place.transport)
        assertTrue(paired.token.startsWith("dusk_sess_"))
        val connected = Connector(paired.place, paired.token, null).connect()
        chat(connected, f.str("botId")!!, "companion")
        connected.client.transport.close()
    }

    /**
     * The bot's real browser (the fixture's Chrome) through the phone's own client: the page takes the panel's shape at a
     * desktop width, a take makes this phone the driver, a resize reshapes the page, and a release leaves nobody holding it.
     */
    @Test fun liveBrowser() = runBlocking {
        val f = fixture
        assumeTrue("no fixture", f != null)
        assumeTrue("the fixture has no browser", f!!.bool("browser") == true)
        val paired = companion(f)
        val client = Connector(paired.place, paired.token, null).connect().client
        val botId = f.str("botId")!!
        val events = kotlinx.coroutines.channels.Channel<LiveEvent>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        val stream = launch(kotlinx.coroutines.Dispatchers.IO) { client.browserLive(botId, 412, 700, null, null).collect { events.send(it) } }
        var viewer = ""
        suspend fun until(what: String, ms: Long = 60_000, ok: (LiveEvent) -> Boolean): LiveEvent = withTimeout(ms) {
            var found: LiveEvent? = null
            while (found == null) {
                val event = events.receive()
                if (event is LiveEvent.Ready) viewer = event.viewerId
                if (event is LiveEvent.Frame && viewer.isNotEmpty()) launch { client.browserAction(botId, viewer, kotlinx.serialization.json.buildJsonObject { put("type", "ack"); put("seq", event.seq) }) }
                if (event is LiveEvent.Failed) error("$what: the browser failed: ${event.message}")
                if (ok(event)) found = event
            }
            found
        }
        until("ready") { it is LiveEvent.Ready }
        client.browserAction(botId, viewer, BrowserInput.simple("take"))
        until("this phone drives") { it is LiveEvent.Control && it.controller == Controller.You }
        val tall = until("a frame in the panel's shape") { it is LiveEvent.Frame && it.deviceWidth == 1280 } as LiveEvent.Frame
        assertEquals(2175, tall.deviceHeight, "a 412×700 panel gets a 1280×2175 page")
        client.browserAction(botId, viewer, BrowserInput.resize(800, 380))
        until("a frame in the new shape") { it is LiveEvent.Frame && it.deviceHeight == 608 }
        client.browserAction(botId, viewer, BrowserInput.simple("release"))
        until("nobody holds it after release") { it is LiveEvent.Control && it.controller == Controller.Unclaimed }
        stream.cancel()
        client.transport.close()
    }

    /** Typing and Return reach the focused field of a real page once each: Google's search box, through the phone's client. */
    @Test fun typingReachesThePage() = runBlocking {
        val f = fixture
        assumeTrue("no fixture", f != null)
        assumeTrue("the fixture has no browser", f!!.bool("browser") == true)
        val client = Connector(companion(f).place, companion(f).token, null).connect().client
        val botId = f.str("botId")!!
        val events = kotlinx.coroutines.channels.Channel<LiveEvent>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        val stream = launch(kotlinx.coroutines.Dispatchers.IO) { client.browserLive(botId, 412, 700, null, null).collect { events.send(it) } }
        var viewer = ""
        var titles = listOf<String>()
        var frame: ByteArray? = null
        val heard = mutableListOf<String>()
        val began = System.currentTimeMillis()
        val seen = File(System.getProperty("dusk.interopPages") ?: "build/interop-pages").apply { mkdirs() }
        fun keep(name: String) { frame?.let { File(seen, "$name.jpg").writeBytes(it) } }
        suspend fun watch(what: String, ok: () -> Boolean) {
            while (!ok()) {
                when (val event = events.receive()) {
                    is LiveEvent.Ready -> viewer = event.viewerId
                    is LiveEvent.Tabs -> {
                        titles = event.tabs.filter { it.active }.map { it.title }
                        heard += "${System.currentTimeMillis() - began}ms tabs ${event.tabs.map { "${it.title} @ ${it.url.take(48)}${if (it.active) " *" else ""}" }}"
                    }
                    is LiveEvent.Frame -> {
                        frame = event.jpeg
                        if (viewer.isNotEmpty()) launch { client.browserAction(botId, viewer, kotlinx.serialization.json.buildJsonObject { put("type", "ack"); put("seq", event.seq) }) }
                    }
                    is LiveEvent.Url -> heard += "${System.currentTimeMillis() - began}ms url ${event.url.take(64)}"
                    is LiveEvent.Failed -> error("$what: the browser failed: ${event.message}")
                    else -> Unit
                }
            }
        }
        suspend fun until(what: String, ms: Long = 60_000, ok: () -> Boolean) {
            kotlinx.coroutines.withTimeoutOrNull(ms) { watch(what, ok) } ?: throw AssertionError("$what; the tab reads $titles\n" + heard.takeLast(30).joinToString("\n"))
        }
        until("ready") { viewer.isNotEmpty() }
        client.browserAction(botId, viewer, BrowserInput.simple("take"))
        client.browserAction(botId, viewer, BrowserInput.navigate(START_PAGE))
        until("the start page") { titles.any { it == "Google" } }
        kotlinx.coroutines.delay(2_000)
        BrowserInput.text("duskinterop").forEach { client.browserAction(botId, viewer, it) }
        kotlinx.coroutines.withTimeoutOrNull(2_000) { watch("typing") { false } }
        keep("after-typing")
        val typed = assertNotNull(frame, "a frame of the typed page")
        BrowserInput.key(BrowserInput.Key.Enter).forEach { client.browserAction(botId, viewer, it) }
        try {
            until("Return searched for what was typed") { frame?.let { changed(typed, it) > 0.05 } == true }
        } finally {
            keep("after-return")
        }
        client.browserAction(botId, viewer, BrowserInput.simple("release"))
        stream.cancel()
        client.transport.close()
    }

    /** The share of pixels that differ between two JPEG frames of the same size; 1 when their sizes differ. */
    private fun changed(a: ByteArray, b: ByteArray): Double {
        val x = javax.imageio.ImageIO.read(a.inputStream()); val y = javax.imageio.ImageIO.read(b.inputStream())
        if (x.width != y.width || x.height != y.height) return 1.0
        var differ = 0
        for (j in 0 until x.height step 4) for (i in 0 until x.width step 4) {
            val p = x.getRGB(i, j); val q = y.getRGB(i, j)
            val d = Math.abs((p shr 16 and 255) - (q shr 16 and 255)) + Math.abs((p shr 8 and 255) - (q shr 8 and 255)) + Math.abs((p and 255) - (q and 255))
            if (d > 48) differ++
        }
        return differ.toDouble() / ((x.width / 4) * (x.height / 4))
    }

    @Test fun typedCodeOverTheRelay() = runBlocking {
        val f = fixture
        assumeTrue("no fixture", f != null)
        val code = f!!.obj("relay")!!.str("code")
        assumeTrue("no typed code", code != null)
        val payload = Pairing.resolveTypedCode(code!!, f.str("relayBase")!!)
        assertEquals(Links.parseMobileLink(f.obj("relay")!!.str("link")!!), payload)
        val relayOnly = payload.copy(via = payload.via.filterIsInstance<Route.Relay>())
        val keys = Codec.createRelaySecrets()
        val paired = Pairing.redeem(relayOnly, UUID.randomUUID().toString(), device, keys)
        assertNotNull(paired.place.agentPub, "redeem gave the phone its own relay channel")
        val connected = Connector(paired.place.copy(via = emptyList(), origin = null), paired.token, keys).connect()
        assertEquals("relay", connected.route)
        chat(connected, f.str("botId")!!, "relay")
        val routes = connected.client.routes()
        assertNotNull(routes.relay)
        connected.client.transport.close()
    }
}
