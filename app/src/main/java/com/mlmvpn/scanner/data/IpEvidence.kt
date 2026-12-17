package com.mlmvpn.scanner.data

import com.mlmvpn.scanner.utils.IpAddress
import org.json.JSONArray
import org.json.JSONObject

/** Evidence for one address. Network identity is local-only; null means imported from legacy storage. */
data class IpEvidence(
    val ip: String,
    val family: String,
    val sourceId: String,
    val port: Int? = null,
    val networkKey: String? = null,
    val networkKeyVersion: Int = 1,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val lastRealTest: RealTestEvidence? = null,
    val score: Double? = null,
    val successCount: Int = 0,
    val failCount: Int = 0,
    val recordVersion: Int = 2,
) {
    data class RealTestEvidence(
        val at: Long,
        val ok: Boolean,
        val medianDelayMs: Double? = null,
        val jitterMs: Double? = null,
        val lossPercent: Double? = null,
        val downloadMbps: Double? = null,
        val rawMeasurementsMs: List<Double> = emptyList(),
        val stabilityRetestMs: Double? = null,
        val stabilityAttempted: Boolean = false,
        val stableWithinSession: Boolean = false,
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("ip", ip); put("family", family); put("sourceId", sourceId)
        put("port", port ?: JSONObject.NULL); put("networkKey", networkKey ?: JSONObject.NULL)
        put("recordVersion", recordVersion); put("networkKeyVersion", networkKeyVersion)
        put("firstSeenAt", firstSeenAt); put("lastSeenAt", lastSeenAt)
        put("score", score ?: JSONObject.NULL); put("successCount", successCount); put("failCount", failCount)
        lastRealTest?.let { r -> put("lastRealTest", JSONObject().apply {
            put("at", r.at); put("ok", r.ok); put("medianDelayMs", r.medianDelayMs ?: JSONObject.NULL)
            put("jitterMs", r.jitterMs ?: JSONObject.NULL); put("lossPercent", r.lossPercent ?: JSONObject.NULL)
            put("downloadMbps", r.downloadMbps ?: JSONObject.NULL)
            put("rawMeasurementsMs", JSONArray(r.rawMeasurementsMs))
            put("stabilityRetestMs", r.stabilityRetestMs ?: JSONObject.NULL)
            put("stabilityAttempted", r.stabilityAttempted)
            put("stableWithinSession", r.stableWithinSession)
        }) }
    }

    companion object {
        fun fromJson(json: JSONObject): IpEvidence? {
            val ip = canonicalInput(json.optString("ip")) ?: return null
            if (IpAddress.isBogon(ip)) return null
            val now = System.currentTimeMillis()
            val seen = json.optLong("firstSeenAt", now).takeIf { it > 0 } ?: now
            val last = json.optLong("lastSeenAt", seen).takeIf { it > 0 } ?: seen
            val test = json.optJSONObject("lastRealTest")?.let {
                RealTestEvidence(
                    at = it.optLong("at"), ok = it.optBoolean("ok"),
                    medianDelayMs = it.nullableDouble("medianDelayMs"), jitterMs = it.nullableDouble("jitterMs"),
                    lossPercent = it.nullableDouble("lossPercent"), downloadMbps = it.nullableDouble("downloadMbps"),
                    rawMeasurementsMs = it.optJSONArray("rawMeasurementsMs")?.let { values ->
                        (0 until values.length()).mapNotNull { index -> values.optDouble(index).takeIf { value -> value.isFinite() && value > 0 } }
                    }.orEmpty(),
                    stabilityRetestMs = it.nullableDouble("stabilityRetestMs"),
                    stabilityAttempted = it.optBoolean("stabilityAttempted", false),
                    stableWithinSession = it.optBoolean("stableWithinSession", false),
                )
            }
            return IpEvidence(
                ip = ip,
                family = IpAddress.family(ip) ?: return null,
                sourceId = json.optString("sourceId", "legacy").ifBlank { "legacy" },
                port = json.optInt("port").takeIf { it in 1..65535 },
                networkKey = json.optString("networkKey").takeIf { it.isNotBlank() && it != "null" },
                networkKeyVersion = json.optInt("networkKeyVersion", 1).coerceAtLeast(1),
                firstSeenAt = seen, lastSeenAt = last, lastRealTest = test,
                score = json.nullableDouble("score"),
                successCount = json.optInt("successCount").coerceAtLeast(0),
                failCount = json.optInt("failCount").coerceAtLeast(0),
                recordVersion = json.optInt("recordVersion", 2).coerceAtLeast(1),
            )
        }

        private fun canonicalInput(raw: String): String? {
            val trimmed = raw.trim()
            val literal = when {
                trimmed.startsWith("[") -> trimmed.substringAfter('[').substringBefore(']')
                trimmed.count { it == ':' } == 1 && IpAddress.canonical(trimmed.substringBefore(':'))?.contains(':') == false -> trimmed.substringBefore(':')
                else -> trimmed
            }
            return IpAddress.canonical(literal)
        }

        fun legacy(ip: String, at: Long): IpEvidence? {
            val canonical = canonicalInput(ip) ?: return null
            if (IpAddress.isBogon(canonical)) return null
            return IpEvidence(canonical, IpAddress.family(canonical) ?: return null, "legacy", firstSeenAt = at, lastSeenAt = at)
        }

        private fun JSONObject.nullableDouble(key: String): Double? =
            if (!has(key) || isNull(key)) null else optDouble(key).takeIf { it.isFinite() }

        /** Decode old archive arrays into evidence records while retaining order and canonical dedupe. */
        fun migrateLegacy(archives: JSONArray, at: Long): List<IpEvidence> {
            val seen = LinkedHashSet<String>()
            for (i in 0 until archives.length()) {
                val archive = archives.optJSONObject(i) ?: continue
                val ips = archive.optJSONArray("ips") ?: continue
                for (j in 0 until ips.length()) {
                    val entry = legacy(ips.optString(j), at) ?: continue
                    seen.add(entry.ip)
                }
            }
            return seen.mapNotNull { legacy(it, at) }
        }

        fun encode(records: List<IpEvidence>): JSONArray = JSONArray().apply { records.forEach { put(it.toJson()) } }

        fun decode(array: JSONArray): List<IpEvidence> {
            val byKey = LinkedHashMap<String, IpEvidence>()
            for (i in 0 until array.length()) {
                val record = fromJson(array.optJSONObject(i) ?: continue) ?: continue
                val key = "${record.networkKey.orEmpty()}|${record.ip}"
                val prior = byKey[key]
                byKey[key] = if (prior == null || record.lastSeenAt >= prior.lastSeenAt) record else prior
            }
            return byKey.values.toList()
        }
    }
}
