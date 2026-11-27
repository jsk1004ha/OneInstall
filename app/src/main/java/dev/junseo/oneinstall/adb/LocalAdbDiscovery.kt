package dev.junseo.oneinstall.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** Finite, on-demand discovery. Only services on this device's own interfaces qualify. */
internal class LocalAdbDiscovery(context: Context) {
    private val app = context.applicationContext
    private val nsd = app.getSystemService(NsdManager::class.java)
    private val active = ConcurrentHashMap.newKeySet<() -> Unit>()

    suspend fun port(pairing: Boolean, timeoutMs: Long): Int? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { continuation ->
            val finished = AtomicBoolean(false)
            val resolving = AtomicBoolean(false)
            val pending = ConcurrentLinkedQueue<NsdServiceInfo>()
            val multicast = runCatching {
                app.getSystemService(WifiManager::class.java)?.createMulticastLock("OneInstall-discovery")?.apply {
                    setReferenceCounted(false); acquire()
                }
            }.getOrNull()
            lateinit var listener: NsdManager.DiscoveryListener
            lateinit var cancel: () -> Unit
            fun release() {
                runCatching { nsd.stopServiceDiscovery(listener) }
                if (multicast?.isHeld == true) runCatching { multicast.release() }
                pending.clear()
                active.remove(cancel)
            }
            fun finish(port: Int?) {
                if (finished.compareAndSet(false, true)) {
                    release()
                    if (continuation.isActive) continuation.resume(port)
                }
            }
            fun resolveNext() {
                if (finished.get() || !resolving.compareAndSet(false, true)) return
                val next = pending.poll()
                if (next == null) { resolving.set(false); return }
                try {
                    @Suppress("DEPRECATION")
                    nsd.resolveService(next, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, error: Int) {
                            resolving.set(false); resolveNext()
                        }
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            resolving.set(false)
                            @Suppress("DEPRECATION") val host = info.host
                            if (info.port in 1..65535 && host != null && isLocal(host)) finish(info.port)
                            else resolveNext()
                        }
                    })
                } catch (_: RuntimeException) { resolving.set(false); resolveNext() }
            }
            cancel = { finish(null) }
            listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) = Unit
                override fun onDiscoveryStopped(type: String) = Unit
                override fun onStartDiscoveryFailed(type: String, error: Int) { finish(null) }
                override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
                override fun onServiceLost(info: NsdServiceInfo) { pending.remove(info) }
                override fun onServiceFound(info: NsdServiceInfo) {
                    if (!finished.get()) { pending.add(info); resolveNext() }
                }
            }
            active.add(cancel)
            continuation.invokeOnCancellation { cancel() }
            if (!finished.get()) {
                try {
                    nsd.discoverServices(if (pairing) "_adb-tls-pairing._tcp." else "_adb-tls-connect._tcp.",
                        NsdManager.PROTOCOL_DNS_SD, listener)
                } catch (_: RuntimeException) { finish(null) }
            }
        }
    }

    fun stop() { active.toList().forEach { it() } }

    private fun isLocal(address: InetAddress): Boolean = address.isLoopbackAddress ||
        runCatching { NetworkInterface.getByInetAddress(address) != null }.getOrDefault(false)
}
