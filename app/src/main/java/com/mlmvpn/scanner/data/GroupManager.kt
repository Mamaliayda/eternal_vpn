package com.mlmvpn.scanner.data

import android.content.Context
import com.mlmvpn.scanner.models.VpnNode
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.launch

data class CloudGroup(
    val id: String,
    val accountId: String,
    val date: String,
    val title: String,
    val nodes: List<VpnNode>
)

data class ScannerGroup(
    val id: String,
    val date: String,
    val title: String,
    val sourceGroupCount: Int,
    val ipCount: Int,
    val sourceGroupId: String? = null,
    val nodes: List<VpnNode>,
    /**
     * The Config Studio subscriber this group was combined FOR, when it was combined for one.
     *
     * Null on every ordinary scanner group, which is what keeps the two kinds apart on a screen
     * that shows them in one list. A group carrying these three is the only one that can offer
     * «بروزرسانی ساب», because updating a subscription needs to know whose it is and which
     * Cloudflare account holds it — and guessing either from the group's title is how somebody
     * else's link gets rewritten.
     */
    val studioInstallationId: String? = null,
    val studioUserId: String? = null,
    val studioUsername: String? = null,
    /** The configs these were combined from, so the retarget knows what to point at the new IPs. */
    val studioConfigIds: List<String> = emptyList(),
) {
    /** True when this group belongs to a Config Studio subscriber rather than to a cloud group. */
    val isStudio: Boolean
        get() = !studioInstallationId.isNullOrBlank() && !studioUserId.isNullOrBlank()
}

data class IpArchive(
    val id: String,
    val date: String,
    val ips: List<String>
)

class GroupManager private constructor(context: Context) {
    companion object {
        @Volatile
        private var instance: GroupManager? = null

        operator fun invoke(context: Context): GroupManager {
            return instance ?: synchronized(this) {
                instance ?: GroupManager(context.applicationContext).also { instance = it }
            }
        }

        /** The one archive this app keeps; everything older is folded into it on load. */
        const val UNIFIED_ARCHIVE = "unified_archive"
        const val EVIDENCE_VERSION = 2
        const val MAX_EVIDENCE_PER_NETWORK = 50
        const val MAX_EVIDENCE_NETWORKS = 12
        const val POSITIVE_EVIDENCE_TTL_MS = 7 * 24 * 60 * 60 * 1000L
    }

    /**
     * Guards the three lists.
     *
     * This is a process-wide singleton whose lists are plain `mutableListOf`, and they are touched
     * from at least three threads: the IO coroutine in `init`, a scan's teardown on
     * `Dispatchers.Default`, and every button on the main thread. A `clear()`/`addAll()` pair racing
     * a `for` loop over the same list is a ConcurrentModificationException, and an index captured
     * on one thread and used on another writes to whatever moved into that slot.
     */
    private val lock = Any()

    private val prefs = context.getSharedPreferences("group_manager_prefs", Context.MODE_PRIVATE)

    /**
     * The scanner groups, streamed to a file of their own. They used to be one JSON string in
     * these preferences: tens of thousands of configs made a single 46 MB string at every save,
     * and the app ran out of memory (crashes #509-#741, 1.2.40). Read and written a node at a time.
     */
    private val scannerFile = java.io.File(context.filesDir, "scanner_groups.json")
    private val scannerWriter = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "scanner-groups-writer").apply { isDaemon = true } }

    val cloudGroups = mutableListOf<CloudGroup>()
    val scannerGroups = mutableListOf<ScannerGroup>()
    /** Legacy string archive adapter. Existing engines continue to consume [IpArchive.ips]. */
    val ipArchives = mutableListOf<IpArchive>()
    private val evidenceRecords = mutableListOf<IpEvidence>()
    private var archiveDate: String = ""

    private val _cloudGroupsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<CloudGroup>>(emptyList())
    val cloudGroupsFlow: kotlinx.coroutines.flow.StateFlow<List<CloudGroup>> = _cloudGroupsFlow

    private val _scannerGroupsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<ScannerGroup>>(emptyList())
    val scannerGroupsFlow: kotlinx.coroutines.flow.StateFlow<List<ScannerGroup>> = _scannerGroupsFlow

    private val _ipArchivesFlow = kotlinx.coroutines.flow.MutableStateFlow<List<IpArchive>>(emptyList())
    val ipArchivesFlow: kotlinx.coroutines.flow.StateFlow<List<IpArchive>> = _ipArchivesFlow

    private val _ipEvidenceFlow = kotlinx.coroutines.flow.MutableStateFlow<List<IpEvidence>>(emptyList())
    val ipEvidenceFlow: kotlinx.coroutines.flow.StateFlow<List<IpEvidence>> = _ipEvidenceFlow

    init {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            loadCloudGroups()
            loadScannerGroups()
            loadIpArchives()
            _cloudGroupsFlow.value = cloudGroups.toList()
            _scannerGroupsFlow.value = scannerGroups.toList()
            _ipArchivesFlow.value = ipArchives.toList()
        }
    }

    /** The cloud groups as they are now, copied under the lock: safe to walk from any thread. */
    fun cloudGroupsSnapshot(): List<CloudGroup> = synchronized(lock) { cloudGroups.toList() }

    fun loadCloudGroups() = synchronized(lock) {
        val jsonStr = prefs.getString("cloud_groups", "[]") ?: "[]"
        try {
            val arr = JSONArray(jsonStr)
            val list = mutableListOf<CloudGroup>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val nodesArr = obj.getJSONArray("nodes")
                val nodesList = mutableListOf<VpnNode>()
                for (j in 0 until nodesArr.length()) {
                    val nObj = nodesArr.getJSONObject(j)
                    nodesList.add(
                        VpnNode(
                            id = nObj.getString("id"),
                            name = nObj.getString("name"),
                            uri = nObj.getString("uri"),
                            type = nObj.getString("type"),
                            ping = nObj.optString("ping", "Test"),
                            addedAt = nObj.optLong("addedAt", System.currentTimeMillis()),
                            engineType = nObj.optString("engineType", "BPB")
                        )
                    )
                }
                list.add(
                    CloudGroup(
                        id = obj.getString("id"),
                        accountId = obj.getString("accountId"),
                        date = obj.getString("date"),
                        title = obj.optString("title", "Cloud Group"),
                        nodes = nodesList
                    )
                )
            }
            cloudGroups.clear()
            cloudGroups.addAll(list)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun saveCloudGroups() = synchronized(lock) {
        val arr = JSONArray()
        for (g in cloudGroups) {
            val obj = JSONObject()
            obj.put("id", g.id)
            obj.put("accountId", g.accountId)
            obj.put("date", g.date)
            obj.put("title", g.title)
            val nodesArr = JSONArray()
            for (n in g.nodes) {
                val nObj = JSONObject()
                nObj.put("id", n.id)
                nObj.put("name", n.name)
                nObj.put("uri", n.uri)
                nObj.put("type", n.type)
                nObj.put("ping", n.ping)
                nObj.put("addedAt", n.addedAt)
                nObj.put("engineType", n.engineType)
                nodesArr.put(nObj)
            }
            obj.put("nodes", nodesArr)
            arr.put(obj)
        }
        prefs.edit().putString("cloud_groups", arr.toString()).apply()
        _cloudGroupsFlow.value = cloudGroups.toList()
    }

    /**
     * Re-read the combined groups from disk.
     *
     * Public because the combine coach has to resume: after an interruption it needs the group it
     * already saved, which the in-memory list may not hold if the process was rebuilt.
     */
    fun loadScannerGroupsPublic() = loadScannerGroups()

    private fun loadScannerGroups() = synchronized(lock) {
        if (scannerFile.exists()) {
            runCatching { readScannerFile() }
                .onSuccess { scannerGroups.clear(); scannerGroups.addAll(it) }
                .onFailure { android.util.Log.w("GroupManager", "scanner groups: ${it.javaClass.simpleName}") }
            return@synchronized
        }
        // Once: the old copy in the preferences moves to the file.
        val jsonStr = prefs.getString("scanner_groups", "[]") ?: "[]"
        try {
            val arr = JSONArray(jsonStr)
            val list = mutableListOf<ScannerGroup>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val nodesArr = obj.getJSONArray("nodes")
                val nodesList = mutableListOf<VpnNode>()
                for (j in 0 until nodesArr.length()) {
                    val nObj = nodesArr.getJSONObject(j)
                    nodesList.add(
                        VpnNode(
                            id = nObj.getString("id"),
                            name = nObj.getString("name"),
                            uri = nObj.getString("uri"),
                            type = nObj.getString("type"),
                            ping = nObj.optString("ping", "Test"),
                            addedAt = nObj.optLong("addedAt", System.currentTimeMillis()),
                            engineType = nObj.optString("engineType", "BPB")
                        )
                    )
                }
                list.add(
                    ScannerGroup(
                        id = obj.getString("id"),
                        date = obj.getString("date"),
                        title = obj.optString("title", "Scanner Group"),
                        sourceGroupCount = obj.getInt("sourceGroupCount"),
                        ipCount = obj.getInt("ipCount"),
                        sourceGroupId = obj.optString("sourceGroupId", null).takeIf { it != "null" },
                        nodes = nodesList,
                        studioInstallationId = obj.optString("studioInstallationId", "").takeIf { it.isNotBlank() },
                        studioUserId = obj.optString("studioUserId", "").takeIf { it.isNotBlank() },
                        studioUsername = obj.optString("studioUsername", "").takeIf { it.isNotBlank() },
                        studioConfigIds = obj.optJSONArray("studioConfigIds")?.let { ids ->
                            (0 until ids.length()).map { ids.getString(it) }
                        } ?: emptyList(),
                    )
                )
            }
            scannerGroups.clear()
            scannerGroups.addAll(list)
            if (prefs.contains("scanner_groups") && runCatching { writeScannerFile(list) }.isSuccess) {
                prefs.edit().remove("scanner_groups").apply()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun saveScannerGroups() = synchronized(lock) {
        val snapshot = scannerGroups.toList()
        // Off the caller's thread (often the screen's), in order: tens of MB must not stall a tap.
        scannerWriter.execute {
            runCatching { synchronized(scannerFile) { writeScannerFile(snapshot) } }
                .onFailure { android.util.Log.w("GroupManager", "saving scanner groups: ${it.javaClass.simpleName}") }
            if (prefs.contains("scanner_groups")) prefs.edit().remove("scanner_groups").apply()
        }
        _scannerGroupsFlow.value = snapshot
    }

    /** Streams [groups] to [scannerFile]: replaced whole or not at all. */
    private fun writeScannerFile(groups: List<ScannerGroup>) {
        val af = android.util.AtomicFile(scannerFile)
        val out = af.startWrite()
        try {
            val w = android.util.JsonWriter(java.io.BufferedWriter(java.io.OutputStreamWriter(out, Charsets.UTF_8), 64 * 1024))
            w.beginArray()
            for (g in groups) {
                w.beginObject()
                w.name("id").value(g.id); w.name("date").value(g.date); w.name("title").value(g.title)
                w.name("sourceGroupCount").value(g.sourceGroupCount.toLong()); w.name("ipCount").value(g.ipCount.toLong())
                g.sourceGroupId?.let { w.name("sourceGroupId").value(it) }
                g.studioInstallationId?.let { w.name("studioInstallationId").value(it) }
                g.studioUserId?.let { w.name("studioUserId").value(it) }
                g.studioUsername?.let { w.name("studioUsername").value(it) }
                if (g.studioConfigIds.isNotEmpty()) { w.name("studioConfigIds").beginArray(); g.studioConfigIds.forEach { w.value(it) }; w.endArray() }
                w.name("nodes").beginArray()
                for (n in g.nodes) {
                    w.beginObject()
                    w.name("id").value(n.id); w.name("name").value(n.name); w.name("uri").value(n.uri)
                    w.name("type").value(n.type); w.name("ping").value(n.ping); w.name("addedAt").value(n.addedAt)
                    w.name("engineType").value(n.engineType)
                    w.endObject()
                }
                w.endArray()
                w.endObject()
            }
            w.endArray()
            w.flush()
            af.finishWrite(out)
        } catch (e: Exception) {
            af.failWrite(out)
            throw e
        }
    }

    private fun readScannerFile(): List<ScannerGroup> {
        val list = mutableListOf<ScannerGroup>()
        android.util.AtomicFile(scannerFile).openRead().use { input ->
            val r = android.util.JsonReader(java.io.BufferedReader(java.io.InputStreamReader(input, Charsets.UTF_8), 64 * 1024))
            r.beginArray()
            while (r.hasNext()) {
                var id = ""; var date = ""; var title = "Scanner Group"; var sgc = 0; var ipc = 0
                var sgid: String? = null; var sid: String? = null; var suid: String? = null; var suname: String? = null
                val cfgIds = mutableListOf<String>(); val nodes = mutableListOf<VpnNode>()
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "id" -> id = r.nextString()
                        "date" -> date = r.nextString()
                        "title" -> title = r.nextString()
                        "sourceGroupCount" -> sgc = r.nextInt()
                        "ipCount" -> ipc = r.nextInt()
                        "sourceGroupId" -> sgid = r.nextString().takeIf { it != "null" }
                        "studioInstallationId" -> sid = r.nextString().ifBlank { null }
                        "studioUserId" -> suid = r.nextString().ifBlank { null }
                        "studioUsername" -> suname = r.nextString().ifBlank { null }
                        "studioConfigIds" -> { r.beginArray(); while (r.hasNext()) cfgIds += r.nextString(); r.endArray() }
                        "nodes" -> {
                            r.beginArray()
                            while (r.hasNext()) {
                                var nid = ""; var name = ""; var uri = ""; var type = ""; var ping = "Test"
                                var added = System.currentTimeMillis(); var engine = "BPB"
                                r.beginObject()
                                while (r.hasNext()) {
                                    when (r.nextName()) {
                                        "id" -> nid = r.nextString()
                                        "name" -> name = r.nextString()
                                        "uri" -> uri = r.nextString()
                                        "type" -> type = r.nextString()
                                        "ping" -> ping = r.nextString()
                                        "addedAt" -> added = r.nextLong()
                                        "engineType" -> engine = r.nextString()
                                        else -> r.skipValue()
                                    }
                                }
                                r.endObject()
                                nodes += VpnNode(id = nid, name = name, uri = uri, type = type, ping = ping, addedAt = added, engineType = engine)
                            }
                            r.endArray()
                        }
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                list += ScannerGroup(id = id, date = date, title = title, sourceGroupCount = sgc, ipCount = ipc,
                    sourceGroupId = sgid, nodes = nodes, studioInstallationId = sid, studioUserId = suid,
                    studioUsername = suname, studioConfigIds = cfgIds)
            }
            r.endArray()
        }
        return list
    }

    /**
     * Load the archive, folding any historical multi-archive file into the single unified one.
     *
     * The stored `date` is the one written when the archive last CHANGED, and it is read back
     * rather than regenerated. It used to be stamped with `Date()` on every load, so the card
     * always read "last updated: now" no matter how old the addresses were -- a timestamp that
     * could never be wrong because it never said anything.
     */
    fun loadIpArchives() = synchronized(lock) {
        val jsonStr = prefs.getString("ip_archives", "[]") ?: "[]"
        val rawEvidence = prefs.getString("ip_evidence_v2", null)
        try {
            val old = JSONArray(jsonStr)
            var date = ""
            for (i in 0 until old.length()) {
                val obj = old.optJSONObject(i) ?: continue
                if (date.isBlank()) date = obj.optString("date", "")
            }
            archiveDate = date.ifBlank { stampNow() }
            val loaded = rawEvidence?.let { IpEvidence.decode(JSONArray(it)) }?.toMutableList() ?: mutableListOf()
            // One-time migration: after v2 exists, the legacy JSON is only a compatibility adapter,
            // never an input that can resurrect expired or explicitly forgotten evidence.
            if (rawEvidence == null) loaded += IpEvidence.migrateLegacy(old, System.currentTimeMillis())
            evidenceRecords.clear()
            evidenceRecords.addAll(normalizeEvidence(loaded, System.currentTimeMillis()))
            rebuildArchiveAdapter()
            writeIpArchives()
        } catch (e: Exception) {
            android.util.Log.w("GroupManager", "IP evidence load: ${e.javaClass.simpleName}")
        }
    }

    fun saveIpArchives() = synchronized(lock) { writeIpArchives() }

    /** Snapshot of versioned records. Existing consumers should keep using the string archive adapter. */
    fun evidenceSnapshot(): List<IpEvidence> = synchronized(lock) { evidenceRecords.toList() }

    /** Prior successful addresses on this network, returned only as candidates for a fresh test. */
    fun previousWinners(networkKey: String, now: Long = System.currentTimeMillis()): List<IpEvidence> = synchronized(lock) {
        loadIpArchives()
        evidenceRecords.asSequence()
            .filter { it.networkKey == networkKey && it.lastRealTest?.ok == true && now - it.lastRealTest.at in 0..POSITIVE_EVIDENCE_TTL_MS }
            .sortedBy { it.lastRealTest?.medianDelayMs ?: Double.MAX_VALUE }
            .toList()
    }

    fun evidenceForNetwork(networkKey: String, now: Long = System.currentTimeMillis()): List<IpEvidence> = synchronized(lock) {
        loadIpArchives()
        evidenceRecords.filter { it.networkKey == networkKey && (it.lastRealTest?.ok != true || now - it.lastRealTest.at <= POSITIVE_EVIDENCE_TTL_MS) }
    }

    /** Persist measured scan outcomes while maintaining the old plain-string archive for all callers. */
    fun recordEvidence(incoming: List<IpEvidence>): Pair<Int, Int> = synchronized(lock) {
        loadIpArchives()
        val oldIps = ipArchives.firstOrNull()?.ips?.toSet().orEmpty()
        val now = System.currentTimeMillis()
        val byKey = evidenceRecords.associateByTo(LinkedHashMap()) { evidenceKey(it) }
        var added = 0
        var duplicate = 0
        for (raw in incoming) {
            val ip = com.mlmvpn.scanner.utils.IpAddress.canonical(raw.ip) ?: continue
            if (com.mlmvpn.scanner.utils.IpAddress.isBogon(ip)) continue
            val item = raw.copy(ip = ip, family = com.mlmvpn.scanner.utils.IpAddress.family(ip) ?: raw.family)
            val key = evidenceKey(item)
            val prior = byKey[key]
            if (prior == null) {
                byKey[key] = item.copy(firstSeenAt = item.firstSeenAt.takeIf { it > 0 } ?: now, lastSeenAt = now)
                if (ip !in oldIps) added++ else duplicate++
            } else {
                duplicate++
                byKey[key] = item.copy(
                    sourceId = if (item.sourceId == "network:previous-winner") prior.sourceId else item.sourceId,
                    firstSeenAt = prior.firstSeenAt,
                    lastSeenAt = now,
                    successCount = prior.successCount + if (item.lastRealTest?.ok == true) 1 else 0,
                    failCount = prior.failCount + if (item.lastRealTest?.ok == false) 1 else 0,
                )
            }
        }
        evidenceRecords.clear()
        evidenceRecords.addAll(normalizeEvidence(byKey.values.toList(), now))
        archiveDate = stampNow()
        rebuildArchiveAdapter()
        writeIpArchives()
        added to duplicate
    }

    /** Set the compatibility archive; accepted evidence survives, rejected addresses are removed. */
    fun replaceUnifiedArchive(ips: List<String>) = synchronized(lock) {
        loadIpArchives()
        val now = System.currentTimeMillis()
        val accepted = ips.mapNotNull { raw ->
            val ip = com.mlmvpn.scanner.utils.IpAddress.canonical(raw) ?: return@mapNotNull null
            if (com.mlmvpn.scanner.utils.IpAddress.isBogon(ip)) null else ip
        }.distinct().toSet()
        val retained = evidenceRecords.filter { it.ip in accepted }.toMutableList()
        val have = retained.mapTo(HashSet()) { it.ip }
        for (ip in accepted) if (ip !in have) IpEvidence.legacy(ip, now)?.let(retained::add)
        evidenceRecords.clear()
        evidenceRecords.addAll(normalizeEvidence(retained, now))
        archiveDate = stampNow()
        rebuildArchiveAdapter()
        writeIpArchives()
    }

    /** Merge strings for legacy engine callers, retaining source/network attribution when supplied. */
    fun mergeIntoUnifiedArchive(
        ips: List<String>,
        sourceId: String = "legacy",
        networkKey: String? = null,
        port: Int? = null,
    ): Pair<Int, Int> {
        val now = System.currentTimeMillis()
        val records = ips.mapNotNull { raw ->
            val ip = com.mlmvpn.scanner.utils.IpAddress.canonical(raw) ?: return@mapNotNull null
            if (com.mlmvpn.scanner.utils.IpAddress.isBogon(ip)) return@mapNotNull null
            IpEvidence(ip, com.mlmvpn.scanner.utils.IpAddress.family(ip) ?: return@mapNotNull null,
                sourceId, port, networkKey, firstSeenAt = now, lastSeenAt = now)
        }
        return recordEvidence(records)
    }

    /** Remove this network's evidence; no other network or legacy archive is touched. */
    fun forgetNetwork(networkKey: String) = synchronized(lock) {
        loadIpArchives()
        evidenceRecords.removeAll { it.networkKey == networkKey }
        archiveDate = stampNow()
        rebuildArchiveAdapter()
        writeIpArchives()
    }

    /** Drop all versioned and compatibility evidence. */
    fun forgetAllEvidence() = synchronized(lock) {
        evidenceRecords.clear()
        ipArchives.clear()
        archiveDate = stampNow()
        writeIpArchives()
    }

    /** Legacy name retained for existing delete/archive actions. */
    fun clearIpArchives() = forgetAllEvidence()

    private fun evidenceKey(item: IpEvidence) = "${item.networkKey.orEmpty()}|${item.ip}"

    private fun normalizeEvidence(input: List<IpEvidence>, now: Long): List<IpEvidence> {
        val valid = input.mapNotNull { item ->
            val ip = com.mlmvpn.scanner.utils.IpAddress.canonical(item.ip) ?: return@mapNotNull null
            if (com.mlmvpn.scanner.utils.IpAddress.isBogon(ip)) return@mapNotNull null
            if (item.lastRealTest?.ok == true && item.networkKey != null && now - item.lastRealTest.at > POSITIVE_EVIDENCE_TTL_MS) return@mapNotNull null
            item.copy(ip = ip, family = com.mlmvpn.scanner.utils.IpAddress.family(ip) ?: item.family)
        }.distinctBy(::evidenceKey)
        val networkGroups = valid.filter { it.networkKey != null }.groupBy { it.networkKey }
            .entries.sortedByDescending { (_, values) -> values.maxOfOrNull { it.lastSeenAt } ?: 0L }
            .take(MAX_EVIDENCE_NETWORKS)
        val allowedNetworks = networkGroups.map { it.key }.toSet()
        val networkBounded = networkGroups.flatMap { (_, values) -> values.sortedByDescending { it.lastSeenAt }.take(MAX_EVIDENCE_PER_NETWORK) }
        val legacy = valid.filter { it.networkKey == null }
        return (legacy + networkBounded).filter { it.networkKey == null || it.networkKey in allowedNetworks }
    }

    private fun rebuildArchiveAdapter() {
        val distinct = evidenceRecords.map { it.ip }.distinct()
        ipArchives.clear()
        if (distinct.isNotEmpty()) ipArchives.add(IpArchive(UNIFIED_ARCHIVE, archiveDate.ifBlank { stampNow() }, distinct))
        _ipEvidenceFlow.value = evidenceRecords.toList()
        _ipArchivesFlow.value = ipArchives.toList()
    }

    private fun stampNow(): String =
        "Last updated: " + java.text.SimpleDateFormat(
            "yyyy/MM/dd HH:mm", java.util.Locale.US
        ).format(java.util.Date())

    /** Caller holds [lock]. */
    private fun writeIpArchives() {
        rebuildArchiveAdapter()
        val arr = JSONArray()
        for (a in ipArchives) {
            arr.put(JSONObject().put("id", a.id).put("date", a.date).put("ips", JSONArray(a.ips)))
        }
        prefs.edit()
            .putString("ip_archives", arr.toString())
            .putString("ip_evidence_v2", IpEvidence.encode(evidenceRecords).toString())
            .putInt("ip_evidence_version", EVIDENCE_VERSION)
            .apply()
    }

}
