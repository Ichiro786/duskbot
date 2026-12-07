package bot.dusk.nativeapp.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout

data class Connected(val client: WorkspaceClient, val snapshot: Snapshot, val route: String)

/** Opens a paired place over the first of its routes that answers, the one that worked last tried first. */
class Connector(private val place: Place, private val token: String, private val relay: RelaySecrets?) {
    companion object {
        val BACKOFF_MS = longArrayOf(1_000, 5_000, 15_000, 60_000, 180_000, 600_000, 1_800_000)
        fun backoff(attempt: Int): Long = BACKOFF_MS[attempt.coerceIn(0, BACKOFF_MS.size - 1)]
    }

    fun candidates(extra: List<Route> = emptyList()): List<Route> {
        val all = (place.via + extra).distinctBy { Pairing.routeKey(it) }.filter { it !is Route.Relay }.toMutableList<Route>()
        if (place.origin != null && all.none { Pairing.routeKey(it) == place.origin }) {
            all += if (place.transport == "companion") Route.Local(place.origin, "lan", 0) else Route.Https(place.origin)
        }
        val ordered = all.sortedBy { if (it is Route.Local) 0 else 1 }.toMutableList()
        if (place.relayBase != null && place.relayChannel != null && place.agentPub != null && relay != null) {
            ordered += Route.Relay(place.relayBase, place.relayChannel, relay.token, "")
        }
        return Pairing.order(ordered, place.lastRoute)
    }

    fun transport(route: Route): Transport = when (route) {
        is Route.Https -> DirectTransport(route.url, token, "https", route.spki?.let(Http::pinned) ?: Http.base)
        is Route.Local -> DirectTransport(route.url, token, "companion")
        is Route.Relay -> {
            val keys = relay ?: error("no relay keys")
            val key = Codec.deviceChannelKey(keys.priv, place.agentPub ?: error("no agent key"), route.channel)
            RelayChannel(route.base, route.channel, keys.token, key, bearer = token)
        }
    }

    /** The route whose last refusal carried the edge's power word: the public edge, the one address that can wake the home. */
    @Volatile var edge: Route? = null
        private set

    /** The power word of the last connection's refusal, or null when the last one opened or nothing carried one. */
    @Volatile var lastPower: Power? = null
        private set

    /**
     * Where a wake can land, best first. Only the public edge starts a paused machine: a LAN address, the relay or the
     * home's own tunnel reach nothing while it sleeps, so a wake is never sent there.
     */
    fun wakeRoutes(extra: List<Route> = emptyList()): List<Route> {
        val https = candidates(extra).filterIsInstance<Route.Https>()
        val origin = place.origin?.takeIf { place.transport != "companion" }?.let { o -> https.firstOrNull { it.url == o } ?: Route.Https(o) }
        return (listOfNotNull(edge, origin) + https).distinctBy { Pairing.routeKey(it) }
    }

    /** Asks the edge to wake the home; a refusal that carries the edge's word ends it, any other failure tries the next address. */
    suspend fun wake(extra: List<Route> = emptyList(), intent: String = "click") {
        var last: Throwable = java.io.IOException("no address can wake this workspace")
        for (route in wakeRoutes(extra)) {
            val transport = transport(route)
            try {
                WorkspaceClient(transport).wake(intent)
                return
            } catch (e: CancellationException) {
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                last = e
            } catch (e: HttpError) {
                if (e.power != null || e.status == 401) throw e
                last = e
            } catch (e: Exception) {
                last = e
            } finally {
                transport.close()
            }
        }
        throw last
    }

    /** Throws [HttpError] 401 when the workspace no longer knows this phone, so the caller can say so instead of retrying. */
    suspend fun connect(extra: List<Route> = emptyList(), messages: Int = 40): Connected {
        var last: Throwable? = null
        var powered: HttpError? = null
        val routes = candidates(extra)
        for (route in routes) {
            val transport = transport(route)
            val client = WorkspaceClient(transport)
            try {
                val snapshot = withTimeout(if (route is Route.Relay) 25_000 else Pairing.timeout(route, routes).coerceAtLeast(6_000)) { client.snapshot(messages) }
                lastPower = null
                return Connected(client, snapshot, Pairing.routeKey(route))
            } catch (e: CancellationException) {
                transport.close()
                if (e is kotlinx.coroutines.TimeoutCancellationException) { last = e; continue }
                throw e
            } catch (e: HttpError) {
                transport.close()
                if (e.status == 401) throw e
                if (e.power != null) { powered = e; if (route is Route.Https) edge = route }
                last = e
            } catch (e: Exception) {
                transport.close()
                last = e
            }
        }
        lastPower = powered?.power
        throw powered ?: last ?: java.io.IOException("no route")
    }
}
