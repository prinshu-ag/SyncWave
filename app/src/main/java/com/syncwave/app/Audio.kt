package com.syncwave.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.*
import android.net.Uri
import android.os.PowerManager
import kotlinx.coroutines.*
import java.io.*
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class Song(val title: String, val source: String, val progressive: Boolean = false)
data class Tags(val title: String, val artist: String, val art: Bitmap?)

fun interface MusicProvider {
    suspend fun copyTo(file: File)
}

fun provider(context: Context, song: Song) = MusicProvider { file ->
    val uri = Uri.parse(song.source)
    val remote = if (uri.scheme == "https") {
        (URL(song.source).openConnection() as HttpsURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 10000
            readTimeout = 15000
        }
    } else null
    try {
        val stream = if (remote != null) {
            require(remote.responseCode == 200 && remote.contentLengthLong <= Sync.LIMIT)
            remote.inputStream
        } else {
            require(uri.scheme == "content")
            requireNotNull(context.contentResolver.openInputStream(uri))
        }
        stream.use { input ->
            file.outputStream().use { out ->
                val bytes = ByteArray(32768)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(bytes)
                    if (n == -1) break
                    require(Sync.fits(total, n.toLong(), Sync.LIMIT.toLong())) { "128 MiB limit exceeded" }
                    out.write(bytes, 0, n)
                    total += n
                }
                require(total > 0)
            }
        }
    } finally { remote?.disconnect() }
}

fun tags(file: File, fallback: String): Tags {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(file.path)
        val art = r.embeddedPicture?.takeIf { it.size <= 4000000 }?.let {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(it, 0, it.size, opts)
            opts.inSampleSize = (maxOf(opts.outWidth, opts.outHeight) / 512).coerceAtLeast(1)
            opts.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(it, 0, it.size, opts)
        }
        Tags(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: fallback,
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(), art)
    } catch (_: Exception) { Tags(fallback, "", null) }
    finally { r.release() }
}

class Deck(private val context: Context, private val interrupt: () -> Unit) {
    private val manager = requireNotNull(context.getSystemService(AudioManager::class.java))
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attrs).setOnAudioFocusChangeListener { if (it < 0) interrupt() }.build()
    private var player: MediaPlayer? = null
    var prepared = false
        private set
    var volume = 1f
        set(value) { field = value; player?.setVolume(value, value) }
    var duration = 0
    var advance = 0
    var at = 0L
    var base = 0
    var playing = false
    var drift: Long? = null
    private var lastSeek = 0L
    private var rate = 1f
    val position get() = if (prepared) player?.currentPosition ?: 0 else 0

    fun load(file: File, stream: Progressive?, ready: () -> Unit, error: () -> Unit) {
        reset()
        val p = MediaPlayer()
        player = p
        p.setAudioAttributes(attrs)
        p.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
        p.setOnErrorListener { _, _, _ -> if (player === p) { reset(); error() }; true }
        p.setOnPreparedListener {
            if (player === it) {
                duration = it.duration
                if (duration <= 0) { reset(); error() }
                else { prepared = true; ready() }
            }
        }
        p.setOnCompletionListener { if (player === p) { playing = false; manager.abandonAudioFocusRequest(focus) } }
        p.setVolume(volume, volume)
        if (stream == null) p.setDataSource(file.path) else p.setDataSource(stream)
        p.prepareAsync()
    }

    fun seekTo(ms: Int) {
        if (!prepared) return
        player?.seekTo(ms.coerceIn(0, duration).toLong(), MediaPlayer.SEEK_CLOSEST)
        lastSeek = now()
    }

    fun pause() {
        if (prepared && player?.isPlaying == true) player?.pause()
        playing = false
        drift = null
        manager.abandonAudioFocusRequest(focus)
    }

    fun start(): Boolean {
        if (!prepared || manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        player?.start()
        playing = true
        return true
    }

    fun correct(hostNow: Long) {
        val p = player ?: return
        if (!playing || now() - lastSeek < 750 || hostNow < at + 400) return
        val expected = base + hostNow - at + advance
        if (expected !in 0L until duration.toLong()) return
        val stamp = p.timestamp
        val age = stamp?.let { (System.nanoTime() - it.anchorSytemNanoTime) / 1000000 }
        val actual = if (stamp != null && age != null && age in 0L..1000L)
            stamp.anchorMediaTimeUs / 1000 + (age * stamp.mediaClockRate).toLong()
        else position.toLong()
        val late = expected - actual
        drift = late
        if (Sync.seek(late)) seekTo(expected.toInt())
        val speed = if (Sync.seek(late)) 1f else Sync.speed(late)
        if (speed != rate) runCatching {
            p.playbackParams = p.playbackParams.setSpeed(speed)
            rate = speed
        }
    }

    fun reset() {
        player?.release()
        player = null
        prepared = false
        playing = false
        duration = 0
        drift = null
        rate = 1f
        manager.abandonAudioFocusRequest(focus)
    }
}
