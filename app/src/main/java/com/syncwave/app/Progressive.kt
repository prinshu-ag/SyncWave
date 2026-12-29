package com.syncwave.app

import android.media.MediaDataSource
import kotlinx.coroutines.*
import java.io.*
import java.net.URL
import javax.net.ssl.HttpsURLConnection

// MediaPlayer may seek while the writer is still receiving PCM.
class Progressive(val path: File, val pcm: Pcm) : MediaDataSource() {
    private val monitor = java.lang.Object()
    private val storage = RandomAccessFile(path,"rw")
    @Volatile var available = 0L
        private set
    @Volatile var closed = false
        private set

    fun append(bytes: ByteArray, n: Int) = synchronized(monitor) {
        check(!closed && Sync.fits(available,n.toLong(),pcm.size))
        storage.seek(available)
        storage.write(bytes,0,n)
        available += n
        monitor.notifyAll()
    }
    override fun getSize() = pcm.size
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= pcm.size) return -1
        if (size == 0) return 0
        synchronized(monitor) {
            val until = now()+15000
            while (!closed && position >= available && now()<until) monitor.wait(250)
            if (closed || position >= available) throw IOException("Stream interrupted")
            storage.seek(position)
            return storage.read(buffer,offset,minOf(size.toLong(),available-position).toInt())
        }
    }
    override fun close() {
        synchronized(monitor) {
            closed = true
            monitor.notifyAll()
            storage.close()
        }
    }
}

suspend fun streamWave(url: String, target: File, opened: (Progressive)->Unit, update: (Progressive)->Unit) =
    withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpsURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 10000
        conn.readTimeout = 12000
        var source: Progressive? = null
        try {
            require(conn.responseCode == 200)
            DataInputStream(conn.inputStream).use { input ->
                val header = ByteArray(44)
                input.readFully(header)
                val data = Progressive(target,Pcm(header))
                source = data
                data.append(header,44)
                withContext(Dispatchers.Main) { opened(data) }
                val bytes = ByteArray(32768)
                while (data.available < data.pcm.size) {
                    ensureActive()
                    val count = minOf(bytes.size.toLong(),data.pcm.size-data.available).toInt()
                    input.readFully(bytes,0,count)
                    data.append(bytes,count)
                    withContext(Dispatchers.Main) { update(data) }
                }
            }
        } catch (e: Exception) { source?.close(); throw e }
        finally { conn.disconnect() }
    }
