package com.syncwave.app

import android.app.Application
import android.content.*
import android.media.AudioManager
import android.util.Base64
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.*
import java.net.InetAddress
import java.util.UUID

class Room(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("preferences", 0)
    var name by mutableStateOf(prefs.getString("name", android.os.Build.MODEL).orEmpty())
    var lead by mutableIntStateOf(prefs.getInt("lead", 2500))
    var advance by mutableIntStateOf(prefs.getInt("advance", 0))
    var blue by mutableStateOf(prefs.getBoolean("blue", false))
    var autoRetry by mutableStateOf(prefs.getBoolean("retry", true))
    var screen by mutableStateOf("Welcome")
    var host by mutableStateOf(false)
    var active by mutableStateOf(false)
    var invite by mutableStateOf("")
    var status by mutableStateOf("")
    var roomName by mutableStateOf("Listening room")
    var participants by mutableStateOf("")
    var stats by mutableStateOf("")
    var info by mutableStateOf(Tags("", "", null))
    var progress by mutableIntStateOf(0)
    var position by mutableIntStateOf(0)
    var duration by mutableIntStateOf(0)
    var playing by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var pending by mutableStateOf(false)
    var volume by mutableFloatStateOf(1f)
    val queue = mutableStateListOf<Song>()
    var index by mutableIntStateOf(-1)
    val nearby = Discovery(app)
    private val deck = Deck(app) { interrupted() }
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var net: Network? = null
    private var clock = Sync()
    private var synced = false
    private var server: Peer? = null
    private val guests = mutableListOf<Peer>()
    private var id = ""
    private var file: File? = null
    private var wave = false
    private var stream: Progressive? = null
    private var streaming: Job? = null
    private var preparing = false
    private var size = 0L
    private var written = 0L
    private var loading: Job? = null
    private var scheduled: Job? = null
    private var ping: Job? = null
    private var announced = false
    private var seq = 0L
    private var lastSeq = -1L
    private val cache = File(app.cacheDir, "rooms").apply { mkdirs() }
    private val service = Intent(app, PlaybackService::class.java)
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { interrupted() }
    }
    init { clearCache() }

    fun clearCache() {
        if (!active) cache.listFiles()?.filter { it.name.endsWith(".audio") }?.forEach { it.delete() }
    }
    fun save() {
        prefs.edit().putString("name", name).putInt("lead", lead).putInt("advance", advance)
            .putBoolean("blue", blue).putBoolean("retry", autoRetry).apply()
        deck.advance = advance
    }
    fun open(address: String, create: Boolean) {
        if (active) return
        val parts = address.trim().split(":")
        val ip = parts.first()
        if (!ip.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) ||
            !runCatching { InetAddress.getByName(ip).isSiteLocalAddress }.getOrDefault(false) ||
            (!create && (parts.size != 3 || (parts[1].toIntOrNull() ?: 0) !in 1..65535 ||
                !parts[2].matches(Regex("[a-f0-9-]{36}"))))) {
            status = "Use a private IPv4 address and the full invite"
            return
        }
        save()
        host = create
        synced = host
        val key = if (host) UUID.randomUUID().toString() else parts[2]
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val owner = scope
        val network = Network(owner, key,
            { if (active && scope === owner) connected(it) else it.close() },
            { p, msg, at -> if (active && scope === owner) receive(p,msg,at) },
            { if (active && scope === owner) lost(it) },
            { if (active && scope === owner) status = it })
        net = network
        val app = getApplication<Application>()
        app.startForegroundService(service)
        app.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        active = true
        nearby.stop()
        screen = "Room"
        status = "Connecting…"
        if (host) network.listen(ip) { port ->
            invite = "$ip:$port:$key"
            status = "Room open"
            nearby.advertise(roomName, port)
        } else network.join(ip, parts[1].toInt())
        scope.launch {
            var tick = 0
            while (isActive && active && scope === owner) {
                deck.volume = volume
                deck.correct(now() + clock.offset)
                position = deck.position
                playing = deck.playing
                duration = deck.duration
                ready = Sync.ready(deck.prepared, synced, guests.count { !it.ready })
                stats = buildString {
                    if (!host && synced) {
                        append("Offset ${clock.offset} ms · RTT ${clock.rtt} ms · one way ≈ ${clock.rtt / 2.0} ms · jitter ${clock.jitter} ms\n")
                        if (clock.measured) append("Clock drift ≈ ${clock.ppm.toInt()} ppm\n")
                    }
                    deck.drift?.let { append("Timeline error $it ms\n") }
                    append("File $progress%")
                }
                if (tick++ % 4 == 0) {
                    if (host) {
                        participants = "$name · Host\n" + guests.joinToString("\n") {
                            "${it.name} · ${if (it.ready) "Ready" else "Waiting"}\n${it.stats}"
                        }
                        broadcast(packet("PARTICIPANT_LIST", "list" to participants))
                    } else server?.send(packet("PLAYBACK_STATUS", "stats" to stats))
                }
                delay(250)
            }
        }
    }

    private fun connected(peer: Peer) {
        if (host) return
        server = peer
        clock = Sync()
        lastSeq = -1
        peer.send(packet("JOIN", "name" to name.take(32), "version" to 1))
        ping = scope.launch {
            var count = 0
            while (isActive) {
                peer.send(packet("CLOCK_SYNC", "a" to now()))
                delay(if (count++ < 9) 120L else 2000L)
            }
        }
    }
    private fun lost(peer: Peer) {
        guests.remove(peer)
        if (peer === server) {
            server = null
            ping?.cancel()
            synced = false
            clearTrack()
            if (!autoRetry) leave("Connection lost")
        }
    }
    private fun broadcast(msg: JSONObject) = guests.forEach { it.send(msg) }
    private suspend fun receive(p: Peer, msg: JSONObject, at: Long) {
        val type = msg.getString("type")
        if (host) {
            if (p !in guests) {
                require(type == "JOIN" && msg.getInt("version") == 1 && guests.size < 4)
                p.name = msg.getString("name").filterNot { it.isISOControl() }.take(32)
                guests.add(p)
                p.send(packet("JOIN", "room" to roomName))
                if (deck.prepared || stream != null) file?.let { p.distribute(scope, it, id, info.title, stream) }
                return
            }
            when (type) {
                "CLOCK_SYNC" -> p.send(packet(type, "a" to msg.getLong("a"), "b" to at, "c" to now()))
                "BUFFER_READY" -> if (msg.getString("id") == id && !p.ready) {
                    p.ready = true
                    if (deck.playing && !pending) {
                        val start = Sync.schedule(now(), lead)
                        p.send(command("PLAY_AT", start, (deck.base + start - deck.at).toInt()))
                    } else if (pending) p.close()
                    else if (deck.position > 0) p.send(command("SEEK_AT", now()+300, deck.position))
                }
                "PLAYBACK_STATUS" -> p.stats = msg.getString("stats").take(200)
                "LEAVE" -> p.close()
                else -> p.close()
            }
            return
        }
        require(p === server)
        when (type) {
            "JOIN" -> { roomName = msg.getString("room").take(48); status = "Synchronizing clocks" }
            "PARTICIPANT_LIST" -> participants = msg.getString("list").take(1500)
            "CLOCK_SYNC" -> {
                if (clock.add(msg.getLong("a"), msg.getLong("b"), msg.getLong("c"), at) && !synced) {
                    synced = true
                    status = "Clock synchronized"
                    announce()
                }
            }
            "STOP" -> { clearTrack(); status = "Waiting for host" }
            "TRACK_INFO" -> {
                clearTrack()
                id = msg.getString("id").also { require(it.length == 36) }
                size = msg.getLong("size").also { require(it in 1L..Sync.LIMIT.toLong()) }
                wave = msg.getBoolean("wave")
                info = Tags(msg.getString("title").take(180), "", null)
                file = temporary()
                status = "Buffering"
            }
            "DATA" -> {
                if (msg.getString("id") != id) return
                val target = requireNotNull(file)
                val data = Base64.decode(msg.getString("data"), Base64.NO_WRAP)
                require(msg.getLong("offset") == written && Sync.fits(written, data.size.toLong(), size))
                if (wave && written == 0L) {
                    val pcm = Pcm(data)
                    require(pcm.size == size)
                    stream = Progressive(target, pcm)
                }
                val source = stream
                if (source != null) require(source.pcm.micros(written) == msg.getLong("pts"))
                withContext(Dispatchers.IO) {
                    if (source == null) target.appendBytes(data) else source.append(data,data.size)
                }
                written += data.size
                progress = (100 * written / size).toInt()
                if (!preparing && (written == size || source?.pcm?.buffered(written) == true)) prepare(target, info.title)
            }
            "PLAY_AT", "PAUSE_AT", "SEEK_AT", "RESYNC" -> applyCommand(msg)
            "ROOM_CLOSED" -> leave("Host closed the room")
            else -> p.close()
        }
    }

    private fun temporary() = File.createTempFile("track", ".audio", cache)
    private fun announce() {
        if (!host && synced && deck.prepared && !announced) {
            announced = true
            server?.send(packet("BUFFER_READY", "id" to id))
        }
    }
    fun select(i: Int) {
        if (!host || i !in queue.indices) return
        clearTrack()
        broadcast(packet("STOP"))
        index = i
        val song = queue[i]
        id = UUID.randomUUID().toString()
        val target = temporary()
        file = target
        status = "Preparing audio"
        screen = "Playing"
        if (song.progressive) {
            wave = true
            streaming = scope.launch {
                try {
                    streamWave(song.source,target,{ source ->
                        stream = source
                        info = Tags(song.title,"",null)
                        guests.forEach { it.distribute(scope,target,id,song.title,source) }
                    },{ source ->
                        progress = (100*source.available/source.pcm.size).toInt()
                        if (!preparing && source.pcm.buffered(source.available)) prepare(target,song.title)
                    })
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    guests.forEach { it.close() }
                    clearTrack()
                    status = "Stream interrupted or unsupported WAV"
                }
            }
            return
        }
        loading = scope.launch {
            try {
                withContext(Dispatchers.IO) { provider(getApplication(), song).copyTo(target) }
                progress = 100
                prepare(target, song.title)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = "Source unavailable or exceeds 128 MiB"; target.delete() }
        }
    }
    private fun prepare(target: File, title: String) {
        preparing = true
        loading = scope.launch {
            try {
                if (!wave) info = withContext(Dispatchers.IO) { tags(target, title) }
                deck.load(target, stream, {
                    status = "Prepared"
                    if (host && !wave) guests.forEach { it.distribute(scope, target, id, info.title, null) }
                    else announce()
                }, { status = "Unsupported audio" })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = "Could not prepare track" }
        }
    }
    private fun command(type: String, at: Long, pos: Int) =
        packet(type, "id" to id, "seq" to ++seq, "at" to at, "pos" to pos)

    fun control(type: String, pos: Int = deck.position) {
        if (!host || !deck.prepared || pending || (type != "PAUSE_AT" && guests.any { !it.ready })) return
        val at = if (type == "PAUSE_AT") now() + 450 else Sync.schedule(now(), lead)
        val target = when {
            type == "PAUSE_AT" -> (deck.base + at - deck.at).toInt()
            pos >= deck.duration - 50 -> 0
            else -> pos
        }
        val msg = command(type, at, target.coerceIn(0, deck.duration))
        broadcast(msg)
        applyCommand(msg)
    }
    private fun applyCommand(msg: JSONObject) {
        val order = msg.getLong("seq")
        if (msg.getString("id") != id || order <= lastSeq || !deck.prepared) return
        val type = msg.getString("type")
        val at = msg.getLong("at")
        require(at in (now()+clock.offset-10000)..(now()+clock.offset+10000))
        val pos = msg.getInt("pos").coerceIn(0, deck.duration)
        lastSeq = order
        scheduled?.cancel()
        pending = true
        scheduled = scope.launch {
            try {
                if (type != "PAUSE_AT") {
                    deck.pause()
                    deck.seekTo(pos)
                }
                status = "Scheduled"
                delay((clock.local(at, advance) - now()).coerceAtLeast(0))
                if (type == "PAUSE_AT" || type == "SEEK_AT") {
                    deck.pause()
                    deck.seekTo(pos)
                    status = "Paused"
                } else {
                    deck.at = at
                    deck.base = pos
                    status = if (deck.start()) "Playing" else "Audio focus denied"
                }
            } finally { pending = false }
        }
    }
    private fun interrupted() {
        if (!active || !(deck.playing || pending)) return
        scheduled?.cancel()
        if (host) {
            val msg = command("PAUSE_AT", now()+250, deck.position)
            broadcast(msg)
        }
        deck.pause()
        status = "Interrupted • host can resync"
    }

    private fun clearTrack() {
        scheduled?.cancel()
        loading?.cancel()
        streaming?.cancel()
        stream?.close()
        stream = null
        wave = false
        preparing = false
        guests.forEach { it.transfer?.cancel(); it.ready = false }
        deck.reset()
        file?.delete()
        file = null
        id = ""
        written = 0
        progress = 0
        announced = false
        ready = false
        playing = false
        duration = 0
        info = Tags("", "", null)
    }
    fun leave(reason: String = "") {
        nearby.stop()
        if (active) {
            if (host) broadcast(packet("ROOM_CLOSED")) else server?.send(packet("LEAVE"))
            val oldNet = net
            val oldScope = scope
            // Allow the writer to flush the final control frame before closing.
            oldScope.launch(Dispatchers.IO) {
                delay(120)
                oldScope.cancel()
                oldNet?.close()
            }
            getApplication<Application>().unregisterReceiver(noisy)
            getApplication<Application>().stopService(service)
        }
        active = false
        clearTrack()
        guests.clear()
        server = null
        ping?.cancel()
        net = null
        queue.clear()
        index = -1
        invite = ""
        participants = ""
        clock = Sync()
        status = reason
        screen = "Home"
        host = false
        lastSeq = -1
    }
    override fun onCleared() { leave() }
}
