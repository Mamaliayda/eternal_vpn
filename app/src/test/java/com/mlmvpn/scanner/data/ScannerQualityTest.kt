package com.mlmvpn.scanner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannerQualityTest {
    @Test fun settingsClampWorkAndStabilityToTheirHardLimits() {
        val normalized = ScannerQualitySettings(topN = 0, topK = 99, stabilityDelayMinutes = 9).normalized()
        assertEquals(1, normalized.topN)
        assertEquals(1, normalized.topK)
        assertEquals(2, normalized.stabilityDelayMinutes)
        assertFalse(ScannerQualitySettings().enabled)
    }

    @Test fun scoreUsesCentralizedFormulaAndCapsThroughputCredit() {
        assertEquals(190.0, ScannerQualityRanking.score(40.0, 5.0, 10.0, 2.0), 0.0001)
        assertEquals(0.0, ScannerQualityRanking.score(100.0, 0.0, 0.0, 50.0), 0.0001)
        assertEquals(100.0, ScannerQualityRanking.score(100.0, 0.0, 0.0, null), 0.0001)
    }

    @Test fun subnetDiversityKeepsAtMostTwoPerIpv4Slash24AndIpv6Slash48() {
        val input = listOf(
            outcome("1.1.1.1", 1.0), outcome("1.1.1.2", 2.0), outcome("1.1.1.3", 3.0),
            outcome("1.1.2.1", 4.0), outcome("2606:4700::1", 5.0), outcome("2606:4700::2", 6.0),
            outcome("2606:4700::3", 7.0), outcome("2606:4701::1", 8.0),
        )
        val selected = ScannerQualityRanking.diverseTopK(input, 10)
        assertEquals(listOf("1.1.1.1", "1.1.1.2", "1.1.2.1", "2606:4700::1", "2606:4700::2", "2606:4701::1"), selected.map { it.ip })
        assertFalse(selected.any { it.ip == "1.1.1.3" || it.ip == "2606:4700::3" })
    }

    @Test fun failedAndLossyCandidatesAreNotEligibleForDiverseSelection() {
        val rejected = outcome("1.1.1.1", 1.0).copy(rejectedReason = "packet loss at least 50%")
        assertTrue(ScannerQualityRanking.diverseTopK(listOf(rejected), 10).isEmpty())
    }

    private fun outcome(ip: String, score: Double) = QualityOutcome(
        ip = ip, rawMeasurementsMs = listOf(10.0), attempted = 10, failures = 0,
        medianMs = 10.0, jitterMs = 0.0, lossPercent = 0.0, downloadMbps = 1.0, score = score,
    )
}
