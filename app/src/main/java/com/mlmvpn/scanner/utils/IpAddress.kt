package com.mlmvpn.scanner.utils

import java.math.BigInteger
import java.net.Inet6Address
import java.net.InetAddress

/** Strict literal-IP parsing shared by imported candidates, evidence storage and range validation. */
object IpAddress {
    private val v4Pattern = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    private val reservedV4 = listOf(
        "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8",
        "169.254.0.0/16", "172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24",
        "192.88.99.0/24", "192.168.0.0/16", "198.18.0.0/15", "198.51.100.0/24",
        "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4",
    )
    private val reservedV6 = listOf(
        "::/128", "::1/128", "::ffff:0:0/96", "64:ff9b:1::/48", "100::/64",
        "2001:db8::/32", "fc00::/7", "fe80::/10", "ff00::/8",
    )

    fun canonical(raw: String): String? {
        val text = raw.trim()
        val m = v4Pattern.matchEntire(text)
        if (m != null) {
            val octets = m.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
            if (octets.any { it !in 0..255 }) return null
            return octets.joinToString(".")
        }
        if (!text.contains(':') || !Regex("^[0-9A-Fa-f:.]+$").matches(text)) return null
        val address = runCatching { InetAddress.getByName(text) }.getOrNull() as? Inet6Address ?: return null
        val bytes = address.address
        if (bytes.size != 16) return null
        val groups = IntArray(8) { i -> ((bytes[i * 2].toInt() and 255) shl 8) or (bytes[i * 2 + 1].toInt() and 255) }
        return compactV6(groups)
    }

    /** Reject special-use, private, loopback, link-local and multicast literals. */
    fun isBogon(raw: String): Boolean {
        val ip = canonical(raw) ?: return true
        val v4 = v4ToLong(ip)
        if (v4 != null) return reservedV4.any { overlaps(ip, 32, it) }
        return reservedV6.any { overlaps(ip, 128, it) }
    }

    /** CIDR is accepted only when its entire address block is public and its network bits are canonical. */
    fun isPublicCidr(raw: String, expectedFamily: Int? = null): Boolean {
        val parts = raw.trim().split('/')
        if (parts.size != 2) return false
        val address = canonical(parts[0]) ?: return false
        val v4 = address.indexOf(':') < 0
        if (expectedFamily != null && expectedFamily != (if (v4) 4 else 6)) return false
        val bits = parts[1].toIntOrNull() ?: return false
        val width = if (v4) 32 else 128
        if (bits !in 0..width) return false
        val value = toBigInteger(address, v4) ?: return false
        val hostBits = width - bits
        if (hostBits > 0 && value.and(BigInteger.ONE.shiftLeft(hostBits).subtract(BigInteger.ONE)) != BigInteger.ZERO) return false
        val reserved = if (v4) reservedV4 else reservedV6
        return reserved.none { overlaps(address, bits, it) }
    }

    fun family(raw: String): String? = canonical(raw)?.let { if (it.contains(':')) "ipv6" else "ipv4" }

    fun cidrContains(cidr: String, rawIp: String): Boolean {
        val p = cidr.split('/')
        val ip = canonical(rawIp) ?: return false
        if (p.size != 2) return false
        val base = canonical(p[0]) ?: return false
        if (base.contains(':') != ip.contains(':')) return false
        val bits = p[1].toIntOrNull() ?: return false
        val width = if (base.contains(':')) 128 else 32
        if (bits !in 0..width) return false
        val mask = BigInteger.ONE.shiftLeft(width).subtract(BigInteger.ONE)
            .xor(BigInteger.ONE.shiftLeft(width - bits).subtract(BigInteger.ONE))
        val a = toBigInteger(base, width == 32) ?: return false
        val b = toBigInteger(ip, width == 32) ?: return false
        return a.and(mask) == b.and(mask)
    }

    private fun overlaps(ip: String, prefix: Int, reserved: String): Boolean {
        val p = reserved.split('/')
        val rIp = canonical(p[0]) ?: return true
        val v4 = !ip.contains(':')
        if (v4 != !rIp.contains(':')) return false
        val rPrefix = p[1].toInt()
        val width = if (v4) 32 else 128
        val a = toBigInteger(ip, v4) ?: return true
        val b = toBigInteger(rIp, v4) ?: return true
        val common = minOf(prefix, rPrefix)
        val host = width - common
        val mask = BigInteger.ONE.shiftLeft(width).subtract(BigInteger.ONE).xor(BigInteger.ONE.shiftLeft(host).subtract(BigInteger.ONE))
        return a.and(mask) == b.and(mask)
    }

    private fun toBigInteger(ip: String, v4: Boolean): BigInteger? {
        if (v4) return v4ToLong(ip)?.let(BigInteger::valueOf)
        val address = runCatching { InetAddress.getByName(ip) }.getOrNull() as? Inet6Address ?: return null
        return BigInteger(1, address.address)
    }

    private fun v4ToLong(ip: String): Long? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        var value = 0L
        for (part in parts) value = (value shl 8) or (part.toIntOrNull()?.takeIf { it in 0..255 }?.toLong() ?: return null)
        return value
    }

    private fun compactV6(g: IntArray): String {
        var bestAt = -1; var bestLen = 0; var i = 0
        while (i < 8) {
            if (g[i] == 0) {
                var j = i
                while (j < 8 && g[j] == 0) j++
                if (j - i > bestLen && j - i >= 2) { bestAt = i; bestLen = j - i }
                i = j
            } else i++
        }
        if (bestAt < 0) return g.joinToString(":") { it.toString(16) }
        val head = (0 until bestAt).joinToString(":") { g[it].toString(16) }
        val tail = (bestAt + bestLen until 8).joinToString(":") { g[it].toString(16) }
        return "$head::$tail"
    }
}
