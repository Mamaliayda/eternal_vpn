package com.mlmvpn.scanner.data

import android.content.Context
import com.mlmvpn.scanner.utils.IpAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Cloudflare's published edge ranges, with a bounded remote refresh and bundled fallback. */
object CloudflareRangeSource {
    const val IPV4_URL = "https://www.cloudflare.com/ips-v4"
    const val IPV6_URL = "https://www.cloudflare.com/ips-v6"
    const val REFRESH_INTERVAL_MS = 24 * 60 * 60 * 1000L
    const val REQUEST_TIMEOUT_MS = 10_000
    const val MAX_RESPONSE_BYTES = 64 * 1024
    private const val MAX_SINGLE_RESPONSE_BYTES = MAX_RESPONSE_BYTES / 2
    private const val PREFS = "cloudflare_range_source"
    private const val KEY_CACHE = "last_good"
    private const val KEY_ATTEMPT = "last_attempt"
    private const val KEY_UPDATED = "last_updated"

    data class Ranges(val ipv4: List<String>, val ipv6: List<String>, val updatedAt: Long, val usedFallback: Boolean) {
        val totalCount: Int get() = ipv4.size + ipv6.size
    }

    data class Cache(val ipv4: List<String>, val ipv6: List<String>, val updatedAt: Long, val attemptedAt: Long)
    data class Payload(val ipv4: String, val ipv6: String)

    /** Strict plain-list CIDR parser. Rejects host bits, malformed prefixes and special-use blocks. */
    fun parseRanges(text: String, family: Int): List<String> {
        if (family != 4 && family != 6) return emptyList()
        val out = LinkedHashSet<String>()
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            if (line.length > 100 || line.any { it.isWhitespace() } || !IpAddress.isPublicCidr(line, family)) return@forEach
            val address = IpAddress.canonical(line.substringBefore('/')) ?: return@forEach
            val bits = line.substringAfter('/').toIntOrNull() ?: return@forEach
            out += "$address/$bits"
        }
        return out.toList()
    }

    fun sampleIpv6(count: Int, cidrs: List<String>): List<String> {
        if (count <= 0 || cidrs.isEmpty()) return emptyList()
        val rnd = java.security.SecureRandom()
        return (0 until count).mapNotNull { index ->
            val cidr = cidrs.getOrNull(index % cidrs.size) ?: return@mapNotNull null
            val host = cidr.substringBefore('/')
            val bits = cidr.substringAfter('/').toIntOrNull() ?: return@mapNotNull null
            val address = runCatching { java.net.InetAddress.getByName(host) }.getOrNull() ?: return@mapNotNull null
            val width = address.address.size * 8
            if (width != 128 || bits !in 0..128) return@mapNotNull null
            val base = java.math.BigInteger(1, address.address)
            val hostBits = width - bits
            val random = if (hostBits == 0) java.math.BigInteger.ZERO else java.math.BigInteger(hostBits, rnd)
            val bytes = base.add(random).toByteArray().takeLast(16).toByteArray().let { b -> ByteArray(16).also { b.copyInto(it, 16 - b.size) } }
            IpAddress.canonical(java.net.Inet6Address.getByAddress(null, bytes, -1).hostAddress)
        }.distinct()
    }

    fun validPair(ipv4Text: String, ipv6Text: String): Pair<List<String>, List<String>>? {
        val v4 = parseRanges(ipv4Text, 4)
        val v6 = parseRanges(ipv6Text, 6)
        return if (v4.size + v6.size >= 5 && v4.isNotEmpty() && v6.isNotEmpty()) v4 to v6 else null
    }

    fun shouldFetch(cache: Cache?, remoteEnabled: Boolean, now: Long): Boolean =
        remoteEnabled && (cache == null || now - cache.attemptedAt >= REFRESH_INTERVAL_MS)

    /** Choose a valid fresh response, then a prior good cache, then the hardcoded fallback. */
    fun resolve(
        remote: Pair<List<String>, List<String>>?,
        cached: Pair<List<String>, List<String>>?,
        fallbackV4: List<String>,
        fallbackV6: List<String>,
        remoteUpdatedAt: Long,
        cachedUpdatedAt: Long,
    ): Ranges = when {
        remote != null -> Ranges(remote.first, remote.second, remoteUpdatedAt, false)
        cached != null && cached.first.isNotEmpty() && cached.second.isNotEmpty() ->
            Ranges(cached.first, cached.second, cachedUpdatedAt, false)
        else -> Ranges(fallbackV4, fallbackV6, 0L, true)
    }

    suspend fun load(context: Context, remoteEnabled: Boolean = true, now: Long = System.currentTimeMillis()): Ranges =
        withContext(Dispatchers.IO) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val cache = readCache(prefs.getString(KEY_CACHE, null), prefs.getLong(KEY_UPDATED, 0L), prefs.getLong(KEY_ATTEMPT, 0L))
            val fallback4 = CloudflareScanner.DEFAULT_RANGES
            val fallback6 = com.mlmvpn.scanner.data.CfFamily.V6_PREFIXES.map { "$it::/48" }
            val cachedPair = cache?.let { it.ipv4 to it.ipv6 }
            if (!shouldFetch(cache, remoteEnabled, now)) {
                return@withContext resolve(null, cachedPair, fallback4, fallback6, 0L, cache?.updatedAt ?: 0L)
            }
            prefs.edit().putLong(KEY_ATTEMPT, now).apply()
            val fresh = fetchAndParse()
            if (fresh != null) {
                val updated = now
                prefs.edit().putString(KEY_CACHE, JSONObject().put("v4", JSONArray(fresh.first)).put("v6", JSONArray(fresh.second)).toString())
                    .putLong(KEY_UPDATED, updated).apply()
                return@withContext resolve(fresh, null, fallback4, fallback6, updated, 0L)
            }
            resolve(null, cachedPair, fallback4, fallback6, 0L, cache?.updatedAt ?: 0L)
        }

    private suspend fun fetchAndParse(): Pair<List<String>, List<String>>? = withTimeoutOrNull(REQUEST_TIMEOUT_MS.toLong()) {
        coroutineScope {
            val v4 = async(Dispatchers.IO) { fetchText(IPV4_URL) }
            val v6 = async(Dispatchers.IO) { fetchText(IPV6_URL) }
            val a = v4.await() ?: return@coroutineScope null
            val b = v6.await() ?: return@coroutineScope null
            if (a.toByteArray(Charsets.UTF_8).size + b.toByteArray(Charsets.UTF_8).size > MAX_RESPONSE_BYTES) return@coroutineScope null
            validPair(a, b)
        }
    }

    private fun fetchText(url: String): String? {
        var connection: HttpsURLConnection? = null
        return try {
            connection = URL(url).openConnection() as? HttpsURLConnection ?: return null
            connection.connectTimeout = REQUEST_TIMEOUT_MS
            connection.readTimeout = REQUEST_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "text/plain")
            if (connection.responseCode !in 200..299) return null
            val out = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(4096)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > MAX_SINGLE_RESPONSE_BYTES) return null
                    out.write(buffer, 0, n)
                }
            }
            out.toString(Charsets.UTF_8.name())
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun readCache(raw: String?, updatedAt: Long, attemptedAt: Long): Cache? = runCatching {
        val json = JSONObject(raw ?: return null)
        val v4 = readArray(json.optJSONArray("v4"), 4)
        val v6 = readArray(json.optJSONArray("v6"), 6)
        if (v4.isEmpty() || v6.isEmpty() || v4.size + v6.size < 5) return null
        Cache(v4, v6, updatedAt, attemptedAt)
    }.getOrNull()

    private fun readArray(array: JSONArray?, family: Int): List<String> = buildList {
        if (array == null) return@buildList
        for (i in 0 until array.length()) {
            val line = array.optString(i)
            addAll(parseRanges(line, family))
        }
    }.distinct()
}
