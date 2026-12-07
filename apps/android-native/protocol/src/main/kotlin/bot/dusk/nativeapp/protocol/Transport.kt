package bot.dusk.nativeapp.protocol

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resumeWithException

class Reply(val status: Int, headers: Map<String, String>, val body: InputStream) : Closeable {
    val headers: Map<String, String> = headers.mapKeys { it.key.lowercase() }
    val ok get() = status in 200..299
    fun text(): String = body.use { String(it.readBytes()) }
    fun json(): JsonElement? = runCatching { WireJson.parseToJsonElement(text()) }.getOrNull()
    override fun close() = runCatching { body.close() }.let { }
}

/** A refusal, with the Cloud edge's [Power] word when the edge answered in the home's place. */
class HttpError(val status: Int, val answer: JsonElement?, val power: Power? = null) : IOException("http $status")

/** The refusal a non-2xx [Reply] stands for; reads its body. */
fun Reply.refusal(): HttpError {
    val text = runCatching { text() }.getOrDefault("")
    val answer = runCatching { WireJson.parseToJsonElement(text) }.getOrNull()
    return HttpError(status, answer, Power.of(status, headers, text))
}

interface Transport : Closeable {
    val kind: String
    val label: String
    suspend fun call(method: String, path: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null, stream: Boolean = false, timeoutMs: Long = 15_000): Reply
}

suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = continuation.resume(response) { _, _, _ -> response.close() }
    })
}

object Http {
    val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** A workspace whose certificate it made itself is trusted by the SPKI the QR pinned, for that origin's client only;
     * every other certificate still has to pass the platform's own trust. */
    fun pinned(spki: String): OkHttpClient {
        val system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
            .trustManagers.filterIsInstance<X509TrustManager>().first()
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
                val leaf = chain.firstOrNull() ?: throw java.security.cert.CertificateException("no certificate")
                val pin = java.util.Base64.getEncoder().encodeToString(Codec.sha256(leaf.publicKey.encoded))
                if (pin == spki) return
                system.checkServerTrusted(chain, authType)
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
        }
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        return base.newBuilder().sslSocketFactory(context.socketFactory, trust).build()
    }
}

/** The workspace's own https origin or the Mac's companion sidecar: plain requests with the session bearer. */
class DirectTransport(
    private val origin: String,
    private val token: String?,
    override val kind: String,
    private val client: OkHttpClient = Http.base,
) : Transport {
    override val label get() = origin

    override suspend fun call(method: String, path: String, headers: Map<String, String>, body: ByteArray?, stream: Boolean, timeoutMs: Long): Reply {
        require(path.startsWith("/") && !path.startsWith("//"))
        val builder = Request.Builder().url(origin + path)
        val all = Headers.Builder()
        headers.forEach { (k, v) -> all.add(k, v) }
        if (token != null) all.set("Authorization", "Bearer $token")
        builder.headers(all.build())
        val type = headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value?.toMediaTypeOrNull()
        builder.method(method, body?.toRequestBody(type) ?: if (method in setOf("POST", "PUT", "PATCH")) ByteArray(0).toRequestBody(type) else null)
        val client = if (stream) client.newBuilder().readTimeout(70, TimeUnit.SECONDS).build() else client
        val call = client.newCall(builder.build())
        if (!stream) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        val response = call.await()
        val names = response.headers.names().associateWith { response.headers[it].orEmpty() }
        return Reply(response.code, names, response.body.byteStream())
    }

    override fun close() {}
}
