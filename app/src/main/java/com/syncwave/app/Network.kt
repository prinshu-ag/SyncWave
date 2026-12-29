package com.syncwave.app

import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import java.io.*
import java.net.*
import java.util.*
import java.util.concurrent.ConcurrentHashMap

fun now() = SystemClock.elapsedRealtimeNanos() / 1_000_000
fun packet(type: String, vararg fields: Pair<String, Any>) =
    JSONObject().put("type", type).apply { fields.forEach { put(it.first, it.second) } }

fun addresses(): List<String> = runCatching {
    Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap {
        Collections.list(it.inetAddresses)
    }.filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.mapNotNull { it.hostAddress }
}.getOrDefault(emptyList())

class Peer(val socket: Socket) {
    data class Frame(val content: String, val chunk: Boolean = false)
    private val outgoing = Channel<Frame>(80)
    private val window = kotlinx.coroutines.sync.Semaphore(32)
    suspend fun chunk(data: String) {
        window.acquire()
        try { outgoing.send(Frame(data,true)) }
        catch (e: Exception) { window.release(); throw e }
    }
    suspend fun writeTo(wire: Wire) {
        for (frame in outgoing) {
            wire.send(frame.content)
            if (frame.chunk) window.release()
        }
    }
    var name = ""
    var ready = false
    var stats = ""
    var transfer: Job? = null
    fun send(msg: JSONObject) {
        if (outgoing.trySend(Frame(msg.toString())).isFailure) close()
    }
    fun close() {
        transfer?.cancel()
        outgoing.close()
        runCatching { socket.close() }
    }
}

class Network(
    private val scope: CoroutineScope,
    private val key: String,
    private val connected: (Peer) -> Unit,
    private val receive: suspend (Peer, JSONObject, Long) -> Unit,
    private val lost: (Peer) -> Unit,
    private val report: (String) -> Unit
) {
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    @Volatile private var server: ServerSocket? = null

    fun listen(ip: String, started: (Int) -> Unit) = scope.launch(Dispatchers.IO) {
        try {
            ServerSocket(0, 8, InetAddress.getByName(ip)).use { listener ->
                server = listener
                withContext(Dispatchers.Main) { started(listener.localPort) }
                while (isActive) {
                    val s = listener.accept()
                    if (!s.inetAddress.isSiteLocalAddress || sockets.size >= 4) s.close()
                    else {
                        sockets.add(s)
                        launch { session(Peer(s)) }
                    }
                }
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { report("Server stopped: ${e.message}") }
        }
    }

    fun join(ip: String, port: Int) = scope.launch(Dispatchers.IO) {
        var failures = 0
        while (isActive) {
            val s = Socket()
            sockets.add(s)
            val start = now()
            try {
                s.connect(InetSocketAddress(ip, port), 5000)
                session(Peer(s))
            } catch (_: IOException) {
                s.close()
            } finally { sockets.remove(s) }
            if (now() - start > 20000) failures = 0
            withContext(Dispatchers.Main) { report("Disconnected • check invite and Wi-Fi. Retrying…") }
            delay(Sync.retry(failures++))
        }
    }

    private suspend fun session(peer: Peer) {
        val socket = peer.socket
        try {
            socket.soTimeout = 12000
            socket.tcpNoDelay = true
            val wire = Wire(socket.getInputStream(), BufferedOutputStream(socket.getOutputStream()), key)
            wire.handshake()
            coroutineScope {
                val writer = launch {
                    try { peer.writeTo(wire) }
                    finally { peer.close() }
                }
                try {
                    withContext(Dispatchers.Main) { connected(peer) }
                    while (isActive) {
                        val msg = wire.read()
                        val at = now()
                        val json = JSONObject(msg)
                        withContext(Dispatchers.Main) { receive(peer, json, at) }
                    }
                } finally { peer.close(); writer.cancel() }
            }
        } catch (_: Exception) {
            // Authentication, malformed data and timeouts terminate this connection.
        } finally {
            sockets.remove(socket)
            peer.close()
            withContext(Dispatchers.Main) { lost(peer) }
        }
    }

    fun close() {
        runCatching { server?.close() }
        sockets.forEach { runCatching { it.close() } }
    }
}

fun Peer.distribute(scope: CoroutineScope, file: File, id: String, title: String, stream: Progressive?) {
    transfer?.cancel()
    ready = false
    transfer = scope.launch(Dispatchers.IO) {
        try {
            val length = stream?.pcm?.size ?: file.length()
            send(packet("TRACK_INFO", "id" to id, "size" to length, "title" to title.take(180),
                "wave" to (stream != null)))
            file.inputStream().use { input ->
                val buf = ByteArray(32768)
                var offset = 0L
                while (isActive && offset < length) {
                    if (stream != null && offset >= stream.available) {
                        if (stream.closed) throw IOException("Source closed")
                        delay(35)
                        continue
                    }
                    val n = input.read(buf,0,if (stream != null && offset == 0L) 44 else buf.size)
                    if (n < 0) throw EOFException()
                    val data = android.util.Base64.encodeToString(buf, 0, n, android.util.Base64.NO_WRAP)
                    chunk(packet("DATA", "id" to id, "offset" to offset,
                        "pts" to (stream?.pcm?.micros(offset) ?: -1L), "data" to data).toString())
                    offset += n
                }
            }
        } catch (_: CancellationException) { throw CancellationException() }
        catch (_: Exception) { close() }
    }
}
