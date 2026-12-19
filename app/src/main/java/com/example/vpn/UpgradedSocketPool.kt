package com.example.vpn

import android.net.VpnService
import com.example.data.api.VpnServerDto
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class UpgradedSocketPool(
    private val vpnService: VpnService,
    private val server: VpnServerDto,
    private val scope: CoroutineScope,
    private val targetPoolSize: Int = 3,
    private val maxSocketAgeMs: Long = 20_000L,
) {
    private val pool = ConcurrentLinkedDeque<PooledUpgrade>()
    private val inflightRefills = AtomicInteger(0)

    @Volatile
    private var closed: Boolean = false

    private data class PooledUpgrade(
        val connection: PayloadHandshakeHelper.UpgradedConnection,
        val createdAtMs: Long = System.currentTimeMillis(),
    )

    fun acquireOrOpen(timeoutMs: Int = 6000): PayloadHandshakeHelper.UpgradedConnection? {
        if (closed) return null
        val now = System.currentTimeMillis()
        while (true) {
            val item = pool.pollFirst() ?: break
            val sock = item.connection.socket
            val expired = (now - item.createdAtMs > maxSocketAgeMs) || sock.isClosed || !sock.isConnected
            if (!expired) {
                refillAsync()
                return item.connection
            }
            runCatching { sock.close() }
        }
        refillAsync()
        return PayloadHandshakeHelper.openUpgradedSocket(server, vpnService, timeoutMs)
    }

    fun refillAsync() {
        if (closed) return
        if (!server.transport.equals("ws", ignoreCase = true)) return
        val current = pool.size + inflightRefills.get()
        if (current >= targetPoolSize) return

        val needed = targetPoolSize - current
        repeat(needed) {
            if (inflightRefills.incrementAndGet() > targetPoolSize + 1) {
                inflightRefills.decrementAndGet()
                return
            }
            scope.launch(Dispatchers.IO) {
                try {
                    if (closed) return@launch
                    val conn = PayloadHandshakeHelper.openUpgradedSocket(server, vpnService, 5000)
                    if (conn != null) {
                        if (!closed && pool.size < targetPoolSize) {
                            pool.offerLast(PooledUpgrade(conn))
                        } else {
                            runCatching { conn.socket.close() }
                        }
                    }
                } finally {
                    inflightRefills.decrementAndGet()
                }
            }
        }
    }

    fun pruneExpired() {
        val now = System.currentTimeMillis()
        val it = pool.iterator()
        while (it.hasNext()) {
            val item = it.next()
            if (now - item.createdAtMs > maxSocketAgeMs || item.connection.socket.isClosed) {
                if (pool.remove(item)) {
                    runCatching { item.connection.socket.close() }
                }
            }
        }
    }

    fun close() {
        closed = true
        while (true) {
            val item = pool.pollFirst() ?: return
            runCatching { item.connection.socket.close() }
        }
    }
}
