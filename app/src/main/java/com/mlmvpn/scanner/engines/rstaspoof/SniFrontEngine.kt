package com.mlmvpn.scanner.engines.rstaspoof

import android.content.Context
import android.util.Log
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A loopback TCP relay that only transforms the first valid ClientHello flight. */
class SniFrontEngine(
    private val routeIp: String,
    private val routePort: Int,
    private val strategy: SniFrontStrategy,
    private val settings: ClientHelloFragmenter.Settings = ClientHelloFragmenter.Settings(),
    private val listenPort: Int = DEFAULT_LISTEN_PORT,
    private val protectUpstream: (Socket) -> Boolean,
    private val log: (String) -> Unit = {},
) : Closeable {
    companion object {
        const val LISTEN_HOST = "127.0.0.1"
        const val DEFAULT_LISTEN_PORT = 40443
        const val MAX_CONNECTIONS = 24
        const val CONNECT_TIMEOUT_MS = 5_000
        const val FIRST_FLIGHT_TIMEOUT_MS = 20_000
        const val IDLE_TIMEOUT_MS = 90_000
    }

    private val lifecycle = Any()
    private val connections = ConcurrentHashMap.newKeySet<Socket>()
    private val active = AtomicInteger(0)
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var scope: CoroutineScope? = null
    @Volatile private var acceptJob: Job? = null
    @Volatile var isReady: Boolean = false
        private set
    @Volatile var failureReason: String? = null
        private set
    val boundPort: Int get() = listener?.localPort ?: -1
    val activeConnections: Int get() = active.get()

    /** Bind first; readiness is published only after the socket is bound and the accept loop launched. */
    fun start(): Boolean = synchronized(lifecycle) {
        if (isReady && listener?.isBound == true && listener?.isClosed == false && acceptJob?.isActive == true) return@synchronized true
        failureReason = null
        try {
            val server = ServerSocket()
            server.reuseAddress = false
            server.bind(InetSocketAddress(LISTEN_HOST, listenPort), MAX_CONNECTIONS)
            val job = SupervisorJob()
            val engineScope = CoroutineScope(job + Dispatchers.IO)
            listener = server
            scope = engineScope
            acceptJob = engineScope.launch { acceptLoop(server) }
            isReady = server.isBound && !server.isClosed && acceptJob?.isActive == true
            if (!isReady) throw IOException("loopback listener did not bind or accept loop did not start")
            log("listener ready at $LISTEN_HOST:${server.localPort}")
            true
        } catch (t: Throwable) {
            isReady = false
            failureReason = t.message ?: t.javaClass.simpleName
            runCatching { listener?.close() }
            listener = null
            scope?.cancel()
            scope = null
            log("listener start failed: ${t.message ?: t.javaClass.simpleName}")
            false
        }
    }

    private suspend fun acceptLoop(server: ServerSocket) {
        while (currentCoroutineContext().isActive && !server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: SocketException) {
                break
            } catch (e: IOException) {
                if (!server.isClosed) log("accept failed: ${e.message}")
                break
            }
            client.tcpNoDelay = true
            client.soTimeout = IDLE_TIMEOUT_MS
            if (server.isClosed || !isReady || active.incrementAndGet() > MAX_CONNECTIONS) {
                active.decrementAndGet()
                runCatching { client.close() }
                continue
            }
            connections += client
            val connectionScope = scope
            if (connectionScope == null) {
                connections.remove(client)
                active.decrementAndGet()
                runCatching { client.close() }
                continue
            }
            connectionScope.launch {
                try {
                    relay(client)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("relay connection failed: ${e.message ?: e.javaClass.simpleName}")
                } finally {
                    connections.remove(client)
                    active.decrementAndGet()
                    runCatching { client.close() }
                }
            }
        }
        if (listener === server && !server.isClosed) {
            isReady = false
            log("listener accept loop ended unexpectedly")
        }
    }

    private suspend fun relay(client: Socket) = withContext(Dispatchers.IO) {
        val upstream = Socket()
        connections += upstream
        try {
            upstream.tcpNoDelay = true
            upstream.soTimeout = IDLE_TIMEOUT_MS
            val protected = try { protectUpstream(upstream) } catch (e: Exception) {
                log("upstream protect failed: ${e.message}")
                false
            }
            if (!protected) throw IOException("VpnService.protect rejected upstream socket")
            upstream.connect(InetSocketAddress(routeIp, routePort), CONNECT_TIMEOUT_MS)
            log("upstream connected to $routeIp:$routePort")
            kotlinx.coroutines.coroutineScope {
                val clientToServer = launch(Dispatchers.IO) {
                    val input = client.getInputStream()
                    val output = upstream.getOutputStream()
                    client.soTimeout = FIRST_FLIGHT_TIMEOUT_MS
                    val initial = ClientHelloParser.readInitialFlight(input)
                    client.soTimeout = IDLE_TIMEOUT_MS
                    val flight = initial.flight
                    if (flight == null) {
                        output.write(initial.consumedBytes)
                        output.flush()
                        log("first flight not a complete TLS ClientHello; relaying unchanged")
                    } else {
                        ClientHelloFragmenter.writeFlight(output, flight, strategy, settings) { delay(it) }
                        log("first ClientHello relayed with ${strategy.id}")
                    }
                    copy(input, output)
                    runCatching { upstream.shutdownOutput() }
                }
                val serverToClient = launch(Dispatchers.IO) {
                    copy(upstream.getInputStream(), client.getOutputStream())
                    runCatching { client.shutdownOutput() }
                }
                try {
                    clientToServer.join()
                    serverToClient.join()
                } finally {
                    runCatching { client.close() }
                    runCatching { upstream.close() }
                    clientToServer.cancel()
                    serverToClient.cancel()
                }
            }
        } finally {
            connections.remove(upstream)
            runCatching { upstream.close() }
        }
    }

    private fun copy(input: java.io.InputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return
            if (n == 0) continue
            output.write(buffer, 0, n)
            output.flush()
        }
    }

    /** Stop accepting and close every accepted/upstream socket; all relay jobs then unwind. */
    override fun close() {
        val oldScope: CoroutineScope?
        synchronized(lifecycle) {
            if (!isReady && listener == null) return
            isReady = false
            runCatching { listener?.close() }
            listener = null
            oldScope = scope
            scope = null
            acceptJob = null
        }
        connections.toList().forEach { runCatching { it.close() } }
        oldScope?.cancel()
        log("listener stopped; connections closed")
    }
}

/** In-memory bounded log with optional private app-file persistence. */
object SniLog {
    const val PREF_NO_PERSISTENT = "sni_no_persistent_logs"
    private const val FILE_NAME = "rstaspoof.log"
    private const val MAX_MEMORY_LINES = 2_000
    private const val MAX_FILE_BYTES = 512 * 1024
    private val lock = Any()
    private val lines = ArrayDeque<String>()
    @Volatile private var appContext: Context? = null

    fun configure(context: Context) { appContext = context.applicationContext }

    fun noPersistent(context: Context = requireNotNull(appContext)): Boolean =
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_NO_PERSISTENT, false)

    fun setNoPersistent(context: Context, enabled: Boolean) {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putBoolean(PREF_NO_PERSISTENT, enabled).apply()
        synchronized(lock) {
            if (enabled) logFile(context).delete()
        }
        write(context, if (enabled) "persistent logs disabled" else "persistent logs enabled")
    }

    fun write(context: Context?, message: String) {
        val line = "${System.currentTimeMillis()} $message"
        synchronized(lock) {
            lines.addLast(line)
            while (lines.size > MAX_MEMORY_LINES) lines.removeFirst()
            val ctx = context?.applicationContext ?: appContext
            if (ctx != null && !noPersistent(ctx)) {
                runCatching {
                    val file = logFile(ctx)
                    file.parentFile?.mkdirs()
                    file.appendText(line + "\n")
                    if (file.length() > MAX_FILE_BYTES) {
                        val tail = file.readLines().takeLast(1_000)
                        file.writeText(tail.joinToString("\n", postfix = "\n"))
                    }
                }
            }
        }
        Log.d("SniFront", message)
    }

    fun lastLines(context: Context? = appContext, count: Int = 200): List<String> = synchronized(lock) {
        val ctx = context?.applicationContext
        val fromFile = if (ctx != null && !noPersistent(ctx)) runCatching { logFile(ctx).readLines() }.getOrDefault(emptyList()) else emptyList()
        (if (fromFile.isNotEmpty()) fromFile else lines.toList()).takeLast(count.coerceIn(1, 2_000))
    }

    fun clear(context: Context? = appContext) {
        synchronized(lock) {
            lines.clear()
            context?.let { runCatching { logFile(it.applicationContext).delete() } }
        }
    }

    private fun logFile(context: Context) = java.io.File(context.filesDir, FILE_NAME)
}
