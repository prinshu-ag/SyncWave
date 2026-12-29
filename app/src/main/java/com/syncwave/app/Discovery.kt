package com.syncwave.app

import android.content.Context
import android.net.nsd.*
import androidx.compose.runtime.mutableStateMapOf
import android.os.*

class Discovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val type = "_syncwave._tcp."
    val rooms = mutableStateMapOf<String,String>()
    private var ad: NsdManager.RegistrationListener? = null
    private var scan: NsdManager.DiscoveryListener? = null

    fun advertise(name: String, portNumber: Int) {
        val listener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
        }
        ad = listener
        runCatching {
            nsd?.registerService(NsdServiceInfo().apply {
                serviceName = name.take(15).ifBlank { "SyncWave" }
                serviceType = type
                port = portNumber
            }, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }
    @Suppress("DEPRECATION")
    fun browse() {
        stop()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) {}
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceLost(info: NsdServiceInfo) { main.post { rooms.remove(info.serviceName) } }
            override fun onServiceFound(info: NsdServiceInfo) {
                val owner = this
                runCatching {
                    nsd?.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, code: Int) {}
                        override fun onServiceResolved(found: NsdServiceInfo) {
                            val ip = found.host?.hostAddress ?: return
                            main.post { if (scan === owner && ':' !in ip) rooms[found.serviceName] = "$ip:${found.port}:" }
                        }
                    })
                }
            }
        }
        scan = listener
        runCatching { nsd?.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }
    }
    fun stop() {
        ad?.let { runCatching { nsd?.unregisterService(it) } }
        scan?.let { runCatching { nsd?.stopServiceDiscovery(it) } }
        scan = null
        ad = null
        rooms.clear()
    }
}
