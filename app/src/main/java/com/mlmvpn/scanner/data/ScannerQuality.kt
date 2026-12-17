package com.mlmvpn.scanner.data

import android.content.Context
import com.mlmvpn.scanner.engines.arena.ArenaEngine
import com.mlmvpn.scanner.ui.ScannedIP
import com.mlmvpn.scanner.utils.VpnConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/** Opt-in, bounded second pass. The ordinary discovery scan remains unchanged when disabled. */
data class ScannerQualitySettings(
    val enabled: Boolean = false,
    val topN: Int = DEFAULT_TOP_N,
    val topK: Int = DEFAULT_TOP_K,
    val downloadEnabled: Boolean = true,
    val stabilityEnabled: Boolean = false,
    val stabilityDelayMinutes: Int = 1,
) {
    fun normalized() = copy(topN = topN.coerceIn(1, MAX_TOP_N), topK = topK.coerceIn(1, MAX_TOP_K).coerceAtMost(topN.coerceIn(1, MAX_TOP_N)), stabilityDelayMinutes = stabilityDelayMinutes.coerceIn(1, 2))

    companion object {
        const val DEFAULT_TOP_N = 30
        const val DEFAULT_TOP_K = 10
        const val MAX_TOP_N = 100
        const val MAX_TOP_K = 50
        const val MEASUREMENTS = 10
        const val REAL_TEST_CONCURRENCY = 3
        const val DOWNLOAD_CONCURRENCY = 2
        const val DOWNLOAD_BYTES = 512 * 1024L
        const val RUN_DOWNLOAD_CAP_BYTES = 20 * 1024 * 1024L
        const val DOWNLOAD_TIMEOUT_MS = 8_000L
        const val TOTAL_TIMEOUT_MS = 3 * 60_000L
        const val REQUEST_TIMEOUT_MS = 15_000L
        const val FAILURE_ABORT_STREAK = 3

        fun load(context: Context): ScannerQualitySettings {
            val prefs = context.applicationContext.getSharedPreferences("scanner_settings", Context.MODE_PRIVATE)
            return ScannerQualitySettings(
                enabled = prefs.getBoolean("quality_enabled", false),
                topN = prefs.getInt("quality_top_n", DEFAULT_TOP_N),
                topK = prefs.getInt("quality_top_k", DEFAULT_TOP_K),
                downloadEnabled = prefs.getBoolean("quality_download_enabled", true),
                stabilityEnabled = prefs.getBoolean("quality_stability_enabled", false),
                stabilityDelayMinutes = prefs.getInt("quality_stability_delay_minutes", 1),
            ).normalized()
        }

        fun save(context: Context, settings: ScannerQualitySettings) {
            val normalized = settings.normalized()
            context.applicationContext.getSharedPreferences("scanner_settings", Context.MODE_PRIVATE).edit()
                .putBoolean("quality_enabled", normalized.enabled)
                .putInt("quality_top_n", normalized.topN)
                .putInt("quality_top_k", normalized.topK)
                .putBoolean("quality_download_enabled", normalized.downloadEnabled)
                .putBoolean("quality_stability_enabled", normalized.stabilityEnabled)
                .putInt("quality_stability_delay_minutes", normalized.stabilityDelayMinutes)
                .apply()
        }
    }
}

data class QualityProgress(
    val active: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val passed: Int = 0,
    val detail: String? = null,
)

data class QualityOutcome(
    val ip: String,
    val rawMeasurementsMs: List<Double>,
    val attempted: Int,
    val failures: Int,
    val medianMs: Double?,
    val jitterMs: Double?,
    val lossPercent: Double,
    val downloadMbps: Double?,
    val score: Double?,
    val rejectedReason: String? = null,
    val stabilityRetestMs: Double? = null,
    val stabilityAttempted: Boolean = false,
    val stable: Boolean = false,
) {
    val passed: Boolean get() = score != null && rejectedReason == null
}

/** Pure, testable ranking and subnet-bucket logic shared by quality results. */
object ScannerQualityRanking {
    fun score(medianMs: Double, jitterMs: Double, lossPercent: Double, downloadMbps: Double?): Double {
        val throughput = (downloadMbps ?: 0.0).coerceIn(0.0, 20.0)
        return medianMs + 2.0 * jitterMs + 15.0 * lossPercent - throughput * 5.0
    }

    fun bucket(ip: String): String? {
        val canonical = com.mlmvpn.scanner.utils.IpAddress.canonical(ip) ?: return null
        if (!canonical.contains(':')) return canonical.split('.').take(3).joinToString(".") + ".0/24"
        val bytes = runCatching { InetAddress.getByName(canonical).address }.getOrNull() ?: return null
        if (bytes.size != 16) return null
        return bytes.take(6).joinToString("") { "%02x".format(it.toInt() and 255) } + "/48"
    }

    /** Greedy best-first set, with a hard cap of two winners in each IPv4 /24 or IPv6 /48. */
    fun diverseTopK(outcomes: List<QualityOutcome>, limit: Int): List<QualityOutcome> {
        val used = HashMap<String, Int>()
        return outcomes.asSequence().filter { it.passed }.sortedBy { it.score }
            .filter { item ->
                val bucket = bucket(item.ip) ?: return@filter false
                val count = used[bucket] ?: 0
                if (count >= 2) false else { used[bucket] = count + 1; true }
            }
            .take(limit.coerceAtLeast(0)).toList()
    }
}

/** Cancellable quality funnel. All real measurements reuse the scanner's isolated Xray helper. */
object ScannerQualityStage {
    suspend fun run(
        context: Context,
        candidates: List<ScannedIP>,
        baseConfig: String,
        settings: ScannerQualitySettings,
        onProgress: (QualityProgress) -> Unit = {},
        onOutcome: (QualityOutcome) -> Unit = {},
    ): List<QualityOutcome> = coroutineScope {
        val config = settings.normalized()
        if (!config.enabled || candidates.isEmpty()) return@coroutineScope emptyList()
        val top = candidates.asSequence().filter { it.realDelayMs > 0f }
            .sortedBy { it.realDelayMs }.take(config.topN).toList()
        if (top.isEmpty()) return@coroutineScope emptyList()

        val downloadEstimate = top.size.toLong() * ScannerQualitySettings.DOWNLOAD_BYTES
        val downloadBudgetAllowed = config.downloadEnabled && downloadEstimate <= ScannerQualitySettings.RUN_DOWNLOAD_CAP_BYTES
        val downloadSkip = when {
            !config.downloadEnabled -> "download disabled"
            !downloadBudgetAllowed -> "estimated download exceeds 20 MB run cap"
            else -> null
        }
        val results = ConcurrentHashMap<String, QualityOutcome>()
        val done = AtomicInteger(0)
        val passed = AtomicInteger(0)
        val downloadBytesReserved = AtomicLong(0L)
        val realGate = Semaphore(ScannerQualitySettings.REAL_TEST_CONCURRENCY)
        val downloadGate = Semaphore(ScannerQualitySettings.DOWNLOAD_CONCURRENCY)
        val qualityStartedAt = System.currentTimeMillis()
        onProgress(QualityProgress(active = true, total = top.size, detail = downloadSkip))

        withTimeoutOrNull(ScannerQualitySettings.TOTAL_TIMEOUT_MS) {
            top.map { candidate ->
                async(Dispatchers.IO) {
                    realGate.withPermit {
                        val outcome = measureCandidate(
                            context = context.applicationContext,
                            candidate = candidate,
                            baseConfig = baseConfig,
                            downloadEnabled = downloadBudgetAllowed,
                            downloadSkipReason = downloadSkip,
                            downloadGate = downloadGate,
                            downloadBytesReserved = downloadBytesReserved,
                        )
                        results[candidate.ip] = outcome
                        onOutcome(outcome)
                        if (outcome.passed) passed.incrementAndGet()
                        val completed = done.incrementAndGet()
                        onProgress(QualityProgress(
                            active = completed < top.size,
                            completed = completed,
                            total = top.size,
                            passed = passed.get(),
                            detail = outcome.rejectedReason ?: downloadSkip,
                        ))
                    }
                }
            }.forEach { it.await() }
        }
        // Timed-out work is cancelled by withTimeoutOrNull. Stability is only attempted when the
        // selected winners finish early enough to fit its chosen cool-off and retest inside the
        // same hard three-minute quality budget.
        var detail = when {
            done.get() < top.size -> "3-minute quality limit reached"
            else -> downloadSkip
        }
        if (config.stabilityEnabled && done.get() == top.size) {
            val selected = ScannerQualityRanking.diverseTopK(results.values.toList(), config.topK)
            val waitMs = config.stabilityDelayMinutes * 60_000L
            val remaining = ScannerQualitySettings.TOTAL_TIMEOUT_MS - (System.currentTimeMillis() - qualityStartedAt)
            if (selected.isNotEmpty() && remaining > waitMs + 5_000L) {
                onProgress(QualityProgress(active = true, completed = top.size, total = top.size, passed = passed.get(), detail = "waiting for stability retest"))
                delay(waitMs)
                val retested = AtomicInteger(0)
                val stabilityBudget = (ScannerQualitySettings.TOTAL_TIMEOUT_MS - (System.currentTimeMillis() - qualityStartedAt)).coerceAtLeast(1L)
                withTimeoutOrNull(stabilityBudget) {
                    selected.map { winner ->
                        async(Dispatchers.IO) {
                            realGate.withPermit {
                                val candidate = top.first { it.ip == winner.ip }
                                val value = try {
                                    CloudflareScanner().realDelayTestWith(candidate.ip, baseConfig, context.applicationContext, candidate.port).first
                                        .takeIf { it > 0f && it.isFinite() }?.toDouble()
                                } catch (cancel: CancellationException) { throw cancel } catch (_: Throwable) { null }
                                val previous = results[winner.ip] ?: winner
                                val median = previous.medianMs
                                val stable = value != null && median != null && kotlin.math.abs(value - median) <= maxOf(100.0, median * 0.25)
                                val updated = previous.copy(
                                    rawMeasurementsMs = previous.rawMeasurementsMs + listOfNotNull(value),
                                    attempted = previous.attempted + 1,
                                    failures = previous.failures + if (value == null) 1 else 0,
                                    stabilityRetestMs = value,
                                    stabilityAttempted = true,
                                    stable = stable,
                                )
                                results[winner.ip] = updated
                                onOutcome(updated)
                                val count = retested.incrementAndGet()
                                onProgress(QualityProgress(active = count < selected.size, completed = top.size, total = top.size,
                                    passed = passed.get(), detail = "stability retest $count/${selected.size}"))
                            }
                        }
                    }.forEach { it.await() }
                } ?: run { detail = "stability retest stopped by 3-minute limit" }
            } else {
                detail = "stability retest skipped by 3-minute limit"
            }
        }
        onProgress(QualityProgress(active = false, completed = done.get(), total = top.size, passed = passed.get(), detail = detail))
        results.values.sortedBy { it.ip }
    }

    private suspend fun measureCandidate(
        context: Context,
        candidate: ScannedIP,
        baseConfig: String,
        downloadEnabled: Boolean,
        downloadSkipReason: String?,
        downloadGate: Semaphore,
        downloadBytesReserved: AtomicLong,
    ): QualityOutcome {
        val samples = ArrayList<Double>(ScannerQualitySettings.MEASUREMENTS)
        var attempts = 0
        var failures = 0
        var failureStreak = 0
        for (index in 0 until ScannerQualitySettings.MEASUREMENTS) {
            attempts++
            val delayMs = try {
                CloudflareScanner().realDelayTestWith(candidate.ip, baseConfig, context, candidate.port).first
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                0f
            }
            if (delayMs > 0f && delayMs.isFinite()) {
                samples += delayMs.toDouble()
                failureStreak = 0
            } else {
                failures++
                failureStreak++
                if (failureStreak >= ScannerQualitySettings.FAILURE_ABORT_STREAK) break
            }
        }
        val sorted = samples.sorted()
        val median = when {
            sorted.isEmpty() -> null
            sorted.size % 2 == 1 -> sorted[sorted.size / 2]
            else -> (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        val jitter = if (sorted.size >= 2) sorted.last() - sorted.first() else 0.0
        val loss = if (attempts == 0) 100.0 else failures * 100.0 / attempts
        var downloadMbps: Double? = null
        var downloadFailure: String? = downloadSkipReason
        if (downloadEnabled && sorted.isNotEmpty()) {
            val reservation = downloadBytesReserved.addAndGet(ScannerQualitySettings.DOWNLOAD_BYTES)
            if (reservation <= ScannerQualitySettings.RUN_DOWNLOAD_CAP_BYTES) {
                downloadGate.withPermit {
                    val config = downloadConfig(baseConfig, candidate)
                    downloadMbps = config?.let {
                        ArenaEngine.measureSpeed(
                            context = context,
                            config = it,
                            maxBytes = ScannerQualitySettings.DOWNLOAD_BYTES,
                            timeoutMs = ScannerQualitySettings.DOWNLOAD_TIMEOUT_MS,
                            strategyStage = com.mlmvpn.scanner.engines.cfnet.CfStage.SCAN,
                        )
                    }
                }
                if (downloadMbps == null) downloadFailure = "download measurement failed or timed out"
            } else {
                downloadFailure = "20 MB run cap reached"
            }
        }
        val rejected = when {
            median == null -> "real request failed"
            loss >= 50.0 -> "packet loss at least 50%"
            downloadEnabled && downloadMbps == null -> downloadFailure ?: "download measurement failed"
            else -> null
        }
        val score = median?.let { ScannerQualityRanking.score(it, jitter ?: 0.0, loss, downloadMbps) }
        return QualityOutcome(candidate.ip, samples.toList(), attempts, failures, median, jitter, loss, downloadMbps, score, rejected)
    }

    private fun downloadConfig(baseConfig: String, candidate: ScannedIP): VpnConfig? {
        val parsed = VpnConfig.parseUri(baseConfig) ?: return null
        val originalHost = parsed.address
        if (parsed.sni.isBlank()) parsed.sni = parsed.wsHost.ifBlank { originalHost }
        if (parsed.wsHost.isBlank()) parsed.wsHost = originalHost
        if (parsed.xhttpHost.isBlank()) parsed.xhttpHost = originalHost
        parsed.address = candidate.ip
        parsed.port = candidate.port
        return parsed
    }
}
