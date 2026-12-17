package com.mlmvpn.scanner.data

import com.mlmvpn.scanner.utils.IpAddress
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IpEvidenceAndRangesTest {
    @Test fun legacyArchiveMigratesToCanonicalDeduplicatedRecords() {
        val old = JSONArray().put(JSONObject().put("id", "old").put("date", "yesterday")
            .put("ips", JSONArray().put("104.16.0.1").put("104.016.000.001").put("[2606:4700:0000::1]").put("10.0.0.2").put("not-an-ip")))
        val migrated = IpEvidence.migrateLegacy(old, 1234L)
        assertEquals(listOf("104.16.0.1", "2606:4700::1"), migrated.map { it.ip })
        assertTrue(migrated.all { it.sourceId == "legacy" && it.networkKey == null && it.lastRealTest == null })
        assertTrue(migrated.all { it.firstSeenAt == 1234L && it.lastSeenAt == 1234L })
    }

    @Test fun canonicalParserNormalizesAndRejectsInvalidOrBogonLiterals() {
        assertEquals("1.2.3.4", IpAddress.canonical("001.002.003.004"))
        assertEquals("2606:4700::1", IpAddress.canonical("2606:4700:0:0:0:0:0:1"))
        assertNull(IpAddress.canonical("256.1.1.1"))
        assertNull(IpAddress.canonical("example.com"))
        assertTrue(IpAddress.isBogon("192.168.1.2"))
        assertTrue(IpAddress.isBogon("2001:db8::1"))
        assertFalse(IpAddress.isBogon("1.1.1.1"))
        assertTrue(IpAddress.isPublicCidr("1.1.1.0/24", 4))
        assertFalse(IpAddress.isPublicCidr("1.1.1.1/24", 4))
        assertFalse(IpAddress.isPublicCidr("192.168.0.0/16", 4))
    }

    @Test fun rangeParserAndFallbackUseOnlyValidatedPublicCidrs() {
        val v4Text = "1.1.1.0/24\n8.8.8.0/24\n9.9.9.0/24\n104.16.0.0/13\n172.64.0.0/13\n192.168.0.0/16\n1.1.1.1/24\n"
        val v6Text = "2606:4700::/32\n2803:f800::/32\n2a06:98c0::/29\n2400:cb00::/32\n2a01:4f8::/32\nfe80::/10\n2001:db8::/32\n"
        val valid = CloudflareRangeSource.validPair(v4Text, v6Text)
        assertNotNull(valid)
        assertEquals(5, valid!!.first.size)
        assertEquals(5, valid.second.size)
        assertFalse(valid.first.any { it.startsWith("192.168") })
        assertFalse(valid.second.any { it.startsWith("fe80") || it.startsWith("2001:db8") })

        assertNull(CloudflareRangeSource.validPair("1.1.1.0/24", "2606:4700::/32"))
        val fallback = CloudflareRangeSource.resolve(
            remote = null,
            cached = null,
            fallbackV4 = listOf("104.16.0.0/13"),
            fallbackV6 = listOf("2606:4700::/48"),
            remoteUpdatedAt = 0L,
            cachedUpdatedAt = 0L,
        )
        assertTrue(fallback.usedFallback)
        assertEquals(listOf("104.16.0.0/13"), fallback.ipv4)
        val cached = CloudflareRangeSource.resolve(null, listOf("1.1.1.0/24") to listOf("2606:4700::/32"), emptyList(), emptyList(), 0L, 99L)
        assertFalse(cached.usedFallback)
        assertEquals(99L, cached.updatedAt)
    }

    @Test fun rangeRefreshPolicyIsAtMostDailyAndRespectsTheToggle() {
        val cache = CloudflareRangeSource.Cache(listOf("1.1.1.0/24"), listOf("2606:4700::/32"), 5_000L, 10_000L)
        assertFalse(CloudflareRangeSource.shouldFetch(cache, true, 10_000L + CloudflareRangeSource.REFRESH_INTERVAL_MS - 1))
        assertTrue(CloudflareRangeSource.shouldFetch(cache, true, 10_000L + CloudflareRangeSource.REFRESH_INTERVAL_MS))
        assertFalse(CloudflareRangeSource.shouldFetch(cache, false, 10_000L + CloudflareRangeSource.REFRESH_INTERVAL_MS))
        assertTrue(CloudflareRangeSource.shouldFetch(null, true, 10_000L))
    }

    @Test fun evidenceJsonRoundTripPreservesMeasurementsAndNetworkKeyVersion() {
        val item = IpEvidence("1.1.1.1", "ipv4", "cloudflare:test", 443, "wifi|gw", 3, 10, 20,
            IpEvidence.RealTestEvidence(20, true, 45.0, 3.0, 0.0, 2.5, listOf(42.0, 45.0, 48.0), 46.0, true, true),
            score = 51.0, successCount = 2)
        val result = IpEvidence.fromJson(item.toJson())
        assertEquals(item, result)
    }
}
