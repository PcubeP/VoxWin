package dev.voxwin.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Receives JPEG screen captures streamed from the daemon's port+1 WebSocket endpoint.
 *
 * Protocol:
 *   Auth (sent by us):    the shared token as the first text frame — the daemon
 *                         closes the connection if it doesn't match.
 *   First frame (text):   {"type":"stream_info","width":W,"height":H} — original PC resolution.
 *   Subsequent (binary):  one JPEG image per frame (50% scale of the PC screen).
 */
class StreamClient {

    private val http = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    // Trust-all client for wss:// with the daemon's self-signed cert (mirrors VoxwinClient).
    @Suppress("CustomX509TrustManager", "TrustAllX509TrustManager")
    private val trustAllHttp: OkHttpClient by lazy {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
            override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(tm), SecureRandom())
        OkHttpClient.Builder()
            .sslSocketFactory(ctx.socketFactory, tm)
            .hostnameVerifier { _, _ -> true }
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    private val _state = MutableStateFlow(ConnectionState.DISCONNECTED)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _frame = MutableStateFlow<ByteArray?>(null)
    val frame: StateFlow<ByteArray?> = _frame.asStateFlow()

    // The daemon's original PC screen dimensions (before 50% scale).
    var screenWidth: Int = 1920
        private set
    var screenHeight: Int = 1080
        private set

    private var ws: WebSocket? = null

    fun connect(host: String, port: Int, token: String, tls: Boolean = false) {
        if (_state.value == ConnectionState.CONNECTED ||
            _state.value == ConnectionState.CONNECTING
        ) return

        _state.value = ConnectionState.CONNECTING
        val scheme = if (tls) "wss" else "ws"
        val client = if (tls) trustAllHttp else http
        val request = Request.Builder().url("$scheme://$host:$port").build()
        ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                // Authenticate: the daemon expects the token as the first text frame.
                webSocket.send(token)
                _state.value = ConnectionState.CONNECTED
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val obj = Json.parseToJsonElement(text).jsonObject
                    if (obj["type"]?.jsonPrimitive?.content == "stream_info") {
                        screenWidth  = obj["width"]?.jsonPrimitive?.int ?: 1920
                        screenHeight = obj["height"]?.jsonPrimitive?.int ?: 1080
                    }
                } catch (_: Exception) {}
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                _frame.value = bytes.toByteArray()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _state.value = ConnectionState.ERROR
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _state.value = ConnectionState.DISCONNECTED
            }
        })
    }

    fun disconnect() {
        ws?.close(1000, null)
        ws = null
        _state.value = ConnectionState.DISCONNECTED
        _frame.value = null
    }
}
