package bot.dusk.nativeapp.protocol

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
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
        val payload = assertNotNull(Links.parseMobileLink(f!!.str("companionLink")!!))
        val local = payload.copy(via = payload.via.filterIsInstance<Route.Local>())
        assertTrue(local.via.isNotEmpty())
        val paired = Pairing.redeem(local, UUID.randomUUID().toString(), device, null)
        assertEquals("companion", paired.place.transport)
        assertTrue(paired.token.startsWith("dusk_sess_"))
        val connected = Connector(paired.place, paired.token, null).connect()
        chat(connected, f.str("botId")!!, "companion")
        connected.client.transport.close()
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
