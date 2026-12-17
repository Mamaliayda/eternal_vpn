package com.mlmvpn.scanner.engines.rstaspoof

import android.content.Context
import com.mlmvpn.scanner.MyVpnService
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow

/** Public compatibility facade for the local Kotlin SNI front. */
object RstaSpoofManager {
    private const val LISTEN_HOST = SniFrontEngine.LISTEN_HOST
    private const val LISTEN_PORT = SniFrontEngine.DEFAULT_LISTEN_PORT
    private const val PREF_ROUTE_IP = "rsta_connect_ip"
    private const val PREF_ROUTE_PORT = "rsta_connect_port"
    private const val PREF_ROUTE_SNI = "rsta_fake_sni"
    private const val PREF_PROFILE = "rsta_profile"

    /** Raw socket injection, fake-SNI injection and TTL tricks are not available to this app. */
    data class SpoofProfile(
        val id: String,
        val method: String,
        val strategy: String? = null,
        val delaySec: Double? = null,
        val noRaw: Boolean = false,
        val ttlTrick: Boolean = false,
        val firstChunkBytes: Int = 2,
        val chunkBytes: Int = 1200,
        val displayEn: String = id,
        val displayFa: String = id,
        val noteEn: String = "",
        val noteFa: String = "",
    ) {
        fun describe(): String = "${strategy ?: method}${delaySec?.let { " delay=${(it * 1000).toInt()}ms" } ?: ""}"
        fun engineStrategy(): SniFrontStrategy = SniFrontStrategy.from(strategy ?: method)
        fun settings() = ClientHelloFragmenter.Settings(firstChunkBytes, chunkBytes, ((delaySec ?: 0.005) * 1000).toInt())
    }

    private fun profile(
        id: String,
        strategy: String,
        delayMs: Int = 5,
        firstBytes: Int = 2,
        chunkBytes: Int = 1200,
        en: String,
        fa: String,
    ) = SpoofProfile(
        id = id,
        method = strategy,
        strategy = strategy,
        delaySec = delayMs / 1000.0,
        firstChunkBytes = firstBytes,
        chunkBytes = chunkBytes,
        displayEn = en,
        displayFa = fa,
        noteEn = "Unprivileged Kotlin relay; TCP write boundaries are not guaranteed packet boundaries.",
        noteFa = "رلهٔ کاتلین بدون دسترسی ریشه؛ مرز نوشتن TCP تضمین‌کنندهٔ مرز بسته نیست.",
    )

    /** Only techniques the app can implement without raw sockets or root are offered. */
    val PROFILES = listOf(
        profile("combined", "combined", firstBytes = 1, en = "Combined · one-byte lead + paced writes", fa = "ترکیبی · بخش نخست یک‌بایتی و نوشتن زمان‌بندی‌شده"),
        profile("frag-chunk", "fragment", en = "Chunked ClientHello", fa = "تقسیم ClientHello به قطعه‌ها"),
        profile("frag-record", "record_frag", en = "TLS record fragmentation", fa = "تقسیم رکورد TLS"),
        profile("frag-half", "half", en = "ClientHello midpoint", fa = "تقسیم از نیمهٔ ClientHello"),
        profile("frag-sni-split", "sni_split", en = "Split inside SNI hostname", fa = "تقسیم داخل نام میزبان SNI"),
        profile("frag-record-slow", "record_frag", delayMs = 20, en = "TLS records · 20 ms pacing", fa = "رکورد TLS · مکث ۲۰ میلی‌ثانیه"),
        profile("frag-slow", "fragment", delayMs = 20, en = "Chunked · 20 ms pacing", fa = "قطعه‌ای · مکث ۲۰ میلی‌ثانیه"),
        profile("none", "none", delayMs = 0, en = "No fragmentation", fa = "بدون تقسیم‌بندی"),
    )

    const val DEFAULT_PROFILE = "combined"
    private val lock = Any()
    private val holders = AtomicInteger(0)
    @Volatile private var engine: SniFrontEngine? = null
    @Volatile private var applicationContext: Context? = null
    private var lastConnectIp: String? = null
    private var lastConnectPort: Int? = null
    private var lastFakeSni: String? = null
    private var lastProfile: String = DEFAULT_PROFILE

    val isRunningFlow = MutableStateFlow(false)
    val errorFlow = MutableStateFlow<String?>(null)
    val activeStrategyFlow = MutableStateFlow(SniFrontStrategy.from(DEFAULT_PROFILE).id)

    /** Historic preference IDs are mapped to supported behavior; removed methods are not emulated. */
    fun profileOf(id: String?): SpoofProfile {
        val aliases = when (id) {
            "combined-noraw" -> "combined"
            "combined-noraw-record" -> "frag-record"
            "frag-chunk-noraw" -> "frag-chunk"
            // Legacy fake-SNI/TTL options have no safe unprivileged equivalent: use the default
            // supported write strategy rather than suggesting the old behavior still exists.
            "fake-sni", "fake-sni-noraw", "fake-sni-chunk", "combined-ttl" -> DEFAULT_PROFILE
            else -> id
        }
        return PROFILES.firstOrNull { it.id == aliases } ?: PROFILES.first { it.id == DEFAULT_PROFILE }
    }

    fun profileNumber(id: String?): Int = PROFILES.indexOfFirst { it.id == profileOf(id).id } + 1

    /** Claim the listener only after it is ready; a failed start never changes the claim count. */
    fun acquire(context: Context): Boolean = synchronized(lock) {
        val app = context.applicationContext
        applicationContext = app
        SniLog.configure(app)
        if (!ensureRunningLocked(app)) return@synchronized false
        holders.incrementAndGet()
        true
    }

    fun release() = synchronized(lock) {
        val n = holders.get()
        if (n <= 0) return@synchronized
        holders.decrementAndGet()
        if (holders.get() == 0) stopLocked(resetClaims = false)
    }

    /** Restart the listener against the persisted route/profile while preserving existing claims. */
    fun restart(context: Context): Boolean = synchronized(lock) {
        applicationContext = context.applicationContext
        if (holders.get() <= 0) return@synchronized false
        stopLocked(resetClaims = false)
        ensureRunningLocked(context.applicationContext)
    }

    /** Stop immediately regardless of outstanding claims. */
    fun stop() = synchronized(lock) { stopLocked(resetClaims = true) }

    private fun ensureRunningLocked(context: Context): Boolean {
        val current = engine
        if (current?.isReady == true && isPortOpen(LISTEN_HOST, LISTEN_PORT, 200)) {
            errorFlow.value = null
            isRunningFlow.value = true
            return true
        }
        // A listener can lose its accept loop without the owning Activity/service being notified.
        // Retire that scope before starting another; otherwise profile retries leak stale sockets/jobs.
        if (current != null) {
            current.close()
            engine = null
        }
        isRunningFlow.value = false
        val (ip, port, _) = storedRoute(context)
        val selected = storedProfile(context)
        val front = try {
            SniFrontEngine(
                routeIp = ip,
                routePort = port,
                strategy = selected.engineStrategy(),
                settings = selected.settings(),
                protectUpstream = ::protectUpstreamSocket,
                log = { SniLog.write(context, it) },
            )
        } catch (e: IllegalArgumentException) {
            errorFlow.value = "invalid_route"
            SniLog.write(context, "front configuration rejected: ${e.message}")
            return false
        }
        engine = front
        return if (front.start() && isPortOpen(LISTEN_HOST, LISTEN_PORT, 250)) {
            errorFlow.value = null
            activeStrategyFlow.value = selected.engineStrategy().id
            isRunningFlow.value = true
            SniLog.write(context, "front running with ${selected.displayEn} on $LISTEN_HOST:$LISTEN_PORT")
            true
        } else {
            isRunningFlow.value = false
            val error = when {
                front.failureReason?.contains("address already in use", ignoreCase = true) == true -> "port_busy"
                front.isReady -> "listener_closed"
                else -> "listener_start_failed"
            }
            errorFlow.value = error
            SniLog.write(context, "front start failed: $error")
            front.close()
            engine = null
            false
        }
    }

    private fun protectUpstreamSocket(socket: Socket): Boolean {
        val service = MyVpnService.instance ?: return true // no VPN service: normal system routing is the safe fallback
        return try {
            service.protect(socket)
        } catch (e: Exception) {
            SniLog.write(applicationContext, "VpnService.protect error: ${e.message}")
            false
        }
    }

    private fun stopLocked(resetClaims: Boolean) {
        if (resetClaims) holders.set(0)
        val old = engine
        engine = null
        isRunningFlow.value = false
        old?.close()
        if (errorFlow.value == null) SniLog.write(applicationContext, "front stopped")
    }

    fun setRoute(context: Context, connectIp: String, connectPort: Int, fakeSni: String): Boolean = synchronized(lock) {
        val changed = lastConnectIp != connectIp || lastConnectPort != connectPort || lastFakeSni != fakeSni
        lastConnectIp = connectIp
        lastConnectPort = connectPort
        lastFakeSni = fakeSni
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putString(PREF_ROUTE_IP, connectIp)
            .putInt(PREF_ROUTE_PORT, connectPort)
            .putString(PREF_ROUTE_SNI, fakeSni)
            .apply()
        changed
    }

    fun setProfile(context: Context, id: String): Boolean = synchronized(lock) {
        val next = profileOf(id).id
        val changed = lastProfile != next
        lastProfile = next
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_PROFILE, next).apply()
        changed
    }

    fun storedProfile(context: Context): SpoofProfile = synchronized(lock) {
        val id = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_PROFILE, lastProfile)
        profileOf(id)
    }

    fun storedRoute(context: Context): Triple<String, Int, String> = synchronized(lock) {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        Triple(
            lastConnectIp ?: prefs.getString(PREF_ROUTE_IP, null) ?: "188.114.98.0",
            lastConnectPort ?: prefs.getInt(PREF_ROUTE_PORT, 443),
            lastFakeSni ?: prefs.getString(PREF_ROUTE_SNI, null) ?: "security.vercel.com",
        )
    }

    fun isPortOpen(host: String, port: Int, timeoutMs: Int): Boolean {
        if (host == LISTEN_HOST && port == LISTEN_PORT) return engine?.isReady == true
        return try {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs); true }
        } catch (_: Exception) { false }
    }

    /** Kept for old UI/status call sites; a listener is the only process owned by this manager now. */
    fun isProcessAlive(): Boolean = engine?.isReady == true
}
