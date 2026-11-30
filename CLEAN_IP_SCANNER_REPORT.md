# Clean-IP scanner: current behavior and proposed source/funnel design

**Scope:** read-only source investigation on branch `arena/66c2c056-eternal-vpn`, based on repository baseline `b6c1583fc52031740b0ac5fa5d52e081d9701fd5`. This report changes no code. Facts below are verified in the named repository files; proposed behavior is explicitly marked as design. No device runs, traffic capture, battery test, or data-volume measurement was performed for this report.

## Executive summary

The Scanner tab's primary discovery path is a **Cloudflare IPv4-range sampler**, followed by network/config-aware scouting, TCP probes, and a real outbound request through a configured Xray/VPN config. It is not a generic CDN clean-IP crawler. It discovers only a budgeted subset of the bundled Cloudflare ranges, normally seeks 10 successes, and stops at the configured definitive-test budget (or earlier on target); an archive health test instead exhausts the supplied archive list and replaces its contents with winners. The UI's current reusable storage is a single unified list of address strings, not a source/provenance or per-network scanner-results database.

There are additional, distinct clean-IP systems in the app: Cloudflare edge probes/cache (`CfEdge`), per-network Github Tunnel candidate/pick logic (`GtCleanIp`), Arena's independent chooser (`ArenaCleanIp`), and Psiphon's provider-specific Akamai/Fastly edge database (`PsiphonCleanIps`). These should not be presented as one scanner's sources: they test different protocols and carry different traffic. DNS-derived Psiphon candidates and user-imported Psiphon entries are confirmed; no generic user IP-import flow was found in the Scanner tab.

A proposed extension should keep the existing config-specific real test as the authority, add provenance and network-aware memory, and make discovery stages explicit, cancelable, adaptive, and opt-in for expensive/deeper tests. Non-Cloudflare providers belong only behind a config/provider compatibility check; blindly feeding Akamai/Fastly addresses into the current Cloudflare-fronted Xray scanner is not justified by the code.

---

## 1. Main Scanner path: inputs, candidate count and freshness

### 1.1 Scan entry and candidate selection

`app/src/main/java/com/mlmvpn/scanner/data/ScannerManager.kt`, `ScannerManager.startScan(...)`:

```kotlin
val ranges = CloudflareScanner.DEFAULT_RANGES
val ipsToScan = customIps?.distinct()
    ?: runCatching { ScanScout.order(appContext, scanner, ranges, baseConfig, basePort) }
        .getOrElse { scanner.generateIPs(ranges) }
```

Thus discovery uses `ScanScout.order`; a caller-supplied list (the archive health test is one such caller) bypasses discovery. Scout failure falls back to `generateIPs` over the same bundled ranges.

`app/src/main/java/com/mlmvpn/scanner/data/CloudflareScanner.kt`, `DEFAULT_RANGES` contains **16 hardcoded IPv4 CIDRs** (source excerpt):

```kotlin
"103.21.244.0/22", "103.22.200.0/22", "103.31.4.0/22",
"104.16.0.0/13", "104.24.0.0/14", ... "198.41.128.0/17"
```

`generateIPs(cidrList)` selects a random address in each /24 block for CIDRs with prefix length ≤ /24, and one random in-range address for prefixes longer than /24. The current 16 prefixes therefore yield **4,676 candidate strings** on the fallback path (computed from the in-code list and function rule), not every address in Cloudflare's published ranges. Addresses are randomly chosen anew when generation is invoked; there is no scanner-side refresh URL or downloaded range-list cache in this path. `git blame` at the baseline only establishes those lines existed by baseline commit date; it does not establish the original source/update date. **Hardcoded range provenance and most-recent upstream refresh date: unverified.**

`ScanScout.order(...)` in `app/src/main/java/com/mlmvpn/scanner/data/ScanScout.kt`:

- Tests six sampled addresses per IPv4 range in its scout stage and orders ranges according to config-specific TLS / first-request checks. `alive(...)` uses 2,500 ms connect/read socket timeouts and allows a candidate when no judgeable TLS target exists; in normal `order(...)`, a null/non-TLS target instead falls back directly to generated samples.
- Samples all 16 IPv6 prefixes when `hasIpv6Route()` reports a route, then returns up to 400 fresh IPv6 samples across responsive prefixes (or all hardcoded prefixes if none responded), alongside generated IPv4 range candidates, subject to a real family test and deduplication.
- If no base config or TLS scout applicability is absent, it falls back to generated range samples.
- Scout checks are a cheap prioritization/filter stage, not proof that an address will carry useful traffic through the complete tunnel. The main scanner performs a further `ScanScout.alive(...)` check on TCP responders unless the scan is pinned to an underlying network or a shaped prefilter applies.

`app/src/main/java/com/mlmvpn/scanner/data/CfFamily.kt` has 16 hardcoded IPv6 prefix strings; `sampleV6(n, prefixes)` creates random interface IDs distributed round-robin among provided prefixes. `hasIpv6Route()` requires a global IPv6 address and, off the main thread, a TCP connect to `2606:4700:4700::1111:443`; cached route state is held for 60 seconds. Family verdict from real tests is an in-memory `last` value keyed by `GtCleanIp.networkKey(context)`, valid 20 minutes; it is not an IP-result archive. `measure(...)` real-tests up to two already-alive addresses per family by default.

**Freshness/reuse:** discovery addresses are freshly sampled; scout order is recalculated per invocation. A successful real scan IP is noted in `CfEdge` (see §4), and the UI archives successful address strings in a unified archive (see §3). The primary scanner does not consult archive addresses when starting a normal discovery scan; archive entries are separately used by archive health test/combine and other engines. Scanner `ScanResult` carries current run's port and strategy, but the unified archive persists only IP strings and archive date.

### 1.2 Full per-IP pipeline and stop conditions

`CloudflareScanner.startScan(...)` in `app/src/main/java/com/mlmvpn/scanner/data/CloudflareScanner.kt`:

1. Optionally gets/ensures a config-specific `CfNetManager` scan shape for Cloudflare-fronted base configs (not for health tests). A previously proven shape is reused if within the configured freshness window; otherwise `ensure(...)` uses a one-parallel, 75-second `StageBudget`. A scan port proven by that shape is appended to the supplied ports; the supplied ports are not replaced. When a shaped prefilter is needed, the ordinary TLS/alive prefilter is skipped.
2. Launches TCP probe jobs across supplied IPs. Probes use chosen ports in order and stop at the first port that opens. Each port gets strategy-defined repeat probes. Socket connect uses strategy timeout; average TCP ping above the fixed 800 ms ceiling is rejected. Loss and jitter are checked against strategy thresholds. With zero tolerated loss, a failed ping ends repeat probing early.
3. Unless explicitly exempted by the `probeNetwork != null` or shaped-prefilter branch, an open TCP candidate is checked by `ScanScout.alive(ip, port, aliveTarget)`, which targets config-specific first-request/TLS behavior. Alive checks use a semaphore of 32.
4. Candidates go directly to verification for `FAST_SCAN`; otherwise a bounded-time/batch admission queue orders lower loss, lower ping, then lower jitter first.
5. Verifiers call `realDelayTestWith(...)`, which constructs/configures the outbound for the candidate address and runs a real Xray delay request. Every required verification pass must succeed; the worst measured delay is retained. A successful IP is passed to `CfEdge.noteGood(...)` and emitted live.
6. The pipeline stops when verified successes reach the target or definitive tests reach the budget; cancellation propagates to probe workers. A health test sets target and budget equal to the number of distinct custom IPs, so it checks the whole list. Duplicate IPs are claimed only once for verification.

Relevant `CloudflareScanner.startScan` excerpt:

```kotlin
fun finished() = verifiedCount.get() >= target || testedCount.get() >= budget
```

`ScanStrategy.kt` defines:

| Mode | TCP attempts / timeout | Probe / verify concurrency | Admission | Admission bar | Real verify passes |
|---|---|---:|---|---|---:|
| `FAST_SCAN` | 1 / 600 ms | 256 / 8 | direct, no queue window | no loss/jitter bar | 1 |
| `FAST_CONFIG` | 3 / 1,000 ms | 192 / 5 | 1,200 ms or 16 candidates | ≤50% loss; no jitter cap | 1 |
| `STABLE` | 5 / 1,200 ms | 128 / 3 | 1,500 ms or 12 candidates | 0% loss; ≤60 ms jitter | 2 |

All strategies reject average TCP ping above 800 ms in `CloudflareScanner.kt`. At top level `startScan` defaults are budget 50, success target 10 and max concurrency 200; actual strategy concurrency is capped by this max. `ScannerTab.kt` passes test limit clamped to 1–5,000 (fallback 50), target clamped to 1–500 (fallback 10). `CloudflareScanner.startScan` forces budget to at least target. Archive health tests override both with full input count.

Definitive Xray measurement uses `CombineEngine.measureDelay(...)` in `app/src/main/java/com/mlmvpn/scanner/data/CombineEngine.kt`, URL `https://clients3.google.com/generate_204`. It runs each JNI measurement in a separate `xray-delay` daemon thread and requests a separate `:xmeasure` process through `XrayMeasureService`; a coroutine timeout returns 0 after the requested wait, while the abandoned thread retains a semaphore permit until the blocking core call returns. The `CloudflareScanner` real-test default is 15 seconds; combine health measurements pass their own 12-second timeout. `CombineEngine.measureHealthy(...)` has three-way config-test concurrency. A healthy scanner test is *not* a download throughput measurement; scanner field `downloadSpeed` is assigned the measured real delay.

### 1.3 Modes, display and controls

`app/src/main/java/com/mlmvpn/scanner/ui/ScannerTab.kt`, `ScannerSettingsCard(...)`, exposes a base config, three strategy options, success-target field, definitive-test-limit field, and start action. Config ports are derived from selected source-group/base config. No per-network scanner-settings profile, source toggle or data quota control was found in these settings. `ScannerManager` state is exposed through flows and live UI snapshots; no durable per-run scan job/result history was found beyond IP archive storage. Discovery still receives the full ordered candidate list (4,676 IPv4 samples plus up to 400 sampled IPv6 addresses when the route/scout path allows it); the target/test budget usually ends the pipeline before the list is exhausted. Health retest instead sets target and test budget to the full custom-list count.

`ScannerManager.stopScan()` cancels the scan job; UI stop action calls it. `IpScanService` mirrors progress in a foreground notification and has an explicit stop action. It holds a partial wake lock for at most 30 minutes. `NetworkWatchdog` pauses on observed network loss, and on a long failure streak (400 failures and ≥15 seconds without success) checks whether a known destination carries data; if not, it pauses and rechecks every 5 seconds. These are stop/pause safeguards, **not** a byte or battery budget.

---

## 2. Candidate/IP-source inventory

The table distinguishes sources that feed the Scanner tab from other clean-IP features. "Dynamic refresh" means candidate discovery source, not runtime random sampling.

| Source | Verified path / entry point | Format and scale | Refresh, cache, fallback, validation, attribution |
|---|---|---|---|
| Main scanner bundled ranges | `scanner/data/CloudflareScanner.kt`, `DEFAULT_RANGES`, `generateIPs` | 16 hardcoded Cloudflare IPv4 CIDRs; generates 4,676 current candidate addresses (one per /24 block or one for narrower CIDRs). | No fetch/cache or source metadata in scanner path; samples randomized per run. Scout exception fallback repeats this source. Original upstream/source update date **unverified**. |
| Main scanner IPv6 sampler | `scanner/data/CfFamily.kt`, `V6_PREFIXES`, `sampleV6` | 16 hardcoded Cloudflare IPv6 prefixes; random IID per generated candidate, when IPv6 route exists. Scout's `livePrefixes` can restrict sampling to prefixes with live scout results. | No remote refresh/cache of prefix list identified. Route cache 60 seconds; family verdict 20 minutes, per network key. Prefix provenance/update date beyond comments' 2026-09-28 measured note **unverified**. `isV6` is a colon test, not full address validation. |
| Unified saved-good IP archive | `scanner/data/GroupManager.kt`, `loadIpArchives`, `mergeIntoUnifiedArchive`, `replaceUnifiedArchive`; scanner caller `ScannerManager.archiveFoundIps` | JSON in SharedPreferences key `ip_archives`, each archive has ID/date/IP string array. Older archives fold into `unified_archive`; deduplicated by exact string. Scanner adds addresses only after successful discovery; Arena chooser also merges winner. | One unified list; date stamped on mutation, preserved on load; migration folds old archives; no per-entry source, family, port, test score, tested-at or network identity. No scanner UI import/parser found. Archive health test consumes all its strings and replaces archive with healthy results. Existing addresses loaded from prefs are not shown to be sanitized at archive-load time; scanner's lower layers attempt the supplied address. |
| Archive custom list / health retest | `ScannerTab.kt` archive health dialog -> `ScannerManager.startScan(customIps=archive.ips, isHealthTest=true)` | Exact strings from unified archive, distincted at manager entry. | Exhaustive test: target/budget = list length, then `recordHealthTest` stores only answered list for later confirmation; archive is replaced with healthy strings through explicit confirmation flow. Input max is not enforced here. |
| DNS-resolved addresses for Psiphon clean-IP | `core/tunnel/PsiphonCleanIps.kt`, `harvest(p,count,my)` and scan orchestration | Generated Akamai fronting names are DNS-resolved with up to 16 concurrent workers (220 names when the Akamai `names` source is selected); Fastly generates four fixed `sni.global.fastly.net` names. Resolved IPs are canonicalized and bogon-filtered. The code also has IPv4 /24 and IPv6 last-256 neighbor expansion helpers, random candidates from provider ranges, and user entries. | Separate Psiphon database; no generic Scanner-tab input. Provider certificate regex is used in TLS stage and the real Psiphon probe determines utility. DNS resolver/network attribution is locally derived; no remote IP feed identified. Scan completion sorts and truncates stored list to `MAX_KEEP=400`; cache is `files/psiphon/clean-ips.json`. |
| Psiphon hardcoded provider ranges | `core/tunnel/PsiphonCleanIps.kt`, `PROVIDERS` | Akamai: 7 IPv4 CIDRs; Fastly: 3 IPv4 CIDRs. The provider configuration includes Psiphon provider ID, names, certificate regex, ranges. | Hardcoded; URL/source refresh mechanism not identified. The comments describe observed desktop/device testing dates but do not prove upstream source freshness. Addresses are tagged with provider; persisted entries have `provider` and `source` fields. |
| User-imported Psiphon candidates | `core/tunnel/PsiphonCleanIps.kt`, `addUser(ctx,text,provider)` | whitespace/comma/semicolon separated IPv4/IPv6 literals; IPv4 CIDRs /22 through /32 are expanded. `[v6]`, `[v6]:443`, and `v4:443` handling is explicit; bare IPv6 is preserved. | `canonical(...)` normalizes IPv4 and IPv6; bogon/private/link-local ranges rejected; invalid tokens returned in `AddResult.bad`. Existing address is re-tagged `source="user"`; new entries carry provider/source/time. Stored in `files/psiphon/clean-ips.json`, cap `MAX_KEEP=400` (verify retention behavior in file for exact trimming policy). This UI/source is Psiphon-specific, not scanner archive import. |
| `CfEdge` seed and range candidates | `scanner/data/CfEdge.kt`, `SEEDS`, `WIDE`, `REGIONAL`, `find(context,host,want)` | 16 hardcoded single-IP seeds; four wide and three regional IPv4 CIDRs, sampled at 8 and 4 respectively, in addition to up to 10 shuffled seeds. | Checks TCP 443, TLS with chosen SNI and `HEAD /`; any HTTP status line qualifies. Per-network in-memory verdict; good entries persisted in `cf_edge` prefs for up to 2 hours; failures cached 30 minutes. `find` waits each candidate future up to 3×3 seconds and catches timeout as failure. Successful scanner results can call `noteGood`; IPv6 and `CfBogon` entries are rejected there. Source/update date for literal seed list not established by code. This is shared Cloudflare edge reachability, not full tunnel-data proof. |
| Github Tunnel clean-IP candidates | `scanner/engines/github/GtCleanIp.kt`, `candidates`, `pick`, `measure` | Remembered per-network results; unified archive; fresh random sample from 6 hardcoded Cloudflare IPv4 CIDRs; if route exists, random IPv6 samples from `CfFamily`. Default limit 12, then list can include remembered count beyond nominal limit. | Address cleaner strips brackets / certain IPv4 ports; accepts IPv4 via range-check and IPv6 via `CfFamily.isV6` (colon-only). Each candidate is tested through a real outbound request to `GtXray.PROBE_URL` twice, max of 6 concurrent candidates; successful results stored per network (max 6 IPs, at most 12 network keys, timestamp written but `cleanIps()` does not enforce freshness). Source order preserves remembered first, then archive/fresh based on `CfFamily.preferV6`. |
| Arena chooser candidates | `scanner/engines/arena/ArenaCleanIp.kt`, `candidates`, `choose` | Previous winner per `GtCleanIp.networkKey`, supplied `extra` IPs from competitors, last 30 archive entries, 30 fresh random addresses from 6 hardcoded Cloudflare ranges, and 15 IPv6 samples if route exists. | TCP 443 check (1.2 s) with 16 concurrency; real config request twice, 5 concurrency, both required and slower result retained; top 2 attempt same 1 MB download one at a time. Winner stored per network and merged to archive. Code says it prioritizes IPv6 when `CfFamily.preferV6`. It is an independent arena selection path, not ScannerTab discovery. |
| Telegram bridge clean-IP chooser | `scanner/engines/tgproxy/TgCleanIp.kt`, `pick(...)` | Per-network remembered `edges|network|host`; newest 40 usable archive entries; up to four `CfEdge.good`; DNS A/AAAA for the relay host; two random IPv6 candidates if route exists; if fewer than four candidates, `CfEdge.find` fills the set. Cap 16; 6 concurrent real bridge-page requests, two attempts each; up to four then full Telegram probe, keep four. | In `tgbridge` SharedPreferences per network and hostname, up to four; no expiry enforced by `remembered(...)`. Archive snapshots, DNS candidates and `CfEdge` proven edges retain different evidence meanings. The chooser does not add arbitrary DNS IPs to scanner archive; it notes archive winners to `CfEdge` after validation. |
| Cloudflare Worker routing candidates | `scanner/engines/cloud/WorkerRoute.kt`, `ordered(host,base)` | DNS resolver answers for requested host (bogons filtered), in-memory host-agnostic proven verdicts younger than TTL, `CfEdge.good(null,3)`, and two sampled Cloudflare IPv6 addresses if route exists. Empty list fallback invokes `CfEdge.find(null,host,3)`. | Per-host report/verdict cache; request-specific SNI/Host and HTTP/1.1 check; failures fall back to `CfEdge.find`. These are runtime Worker HTTP routing candidates, not main scanner inputs and not full Xray clean-IP proof. |
| Google front (GST) IP list | `scanner/engines/gst/GstConfigManager.kt`, `DEFAULT_IP_LIST`, `getSelectedCleanIpList`; `scanner/engines/gst/GstFront.kt`, `candidates/pick` | 9 hardcoded Google frontend/edge IPv4 literals; user-selected subset stored as JSON string array under default preferences key `gst_clean_ip_list`. Candidates are filtered against that nine-address allowlist; if none, `216.239.38.120`; at most 24 IP/SNI pairs are probed per race. | No remote refresh identified. `GstFront` checks TCP/TLS with verified certificate, SNI and HTTP request for `script.google.com`; if selected pairs fail it widens to remaining default Google IPs with `www.google.com`. Selected list getter/setter parse/store strings without IP validation, but use-site allowlist filters out non-default values. This is a separate Google domain-fronting engine, not Cloudflare Scanner. |
| Engine/config-derived candidates | `GtCleanIp.kt` callers; `ArenaCleanIp.candidates(extra)`; `PsiphonCleanIps`; `TgCleanIp`; `WorkerRoute` | Config addresses may enter through caller-supplied extras, saved config values, or provider DNS; `TgCleanIp` and `WorkerRoute` also use resolver answers at runtime. | There is no common generic engine-address registry in the ScannerTab pipeline verified. For exact config-specific source mapping, see caller-specific builders; do not call these all “scanner inputs.” |
| Cloudflare published IP API / external range source | `scanner/engines/cfdoctor/DoctorEngine.kt` references `https://api.cloudflare.com/client/v4/ips`; `DeepScan.kt` uses scanner ranges plus `172.64.0.0/13`. | Cloudflare API response is used in Doctor code, not the primary ScannerTab `DEFAULT_RANGES` path found here. | No evidence that the ScannerTab refreshes `DEFAULT_RANGES` from that API. Do not assume main scanner ranges are dynamically refreshed. |
| Other source/feed | Repository search for clean-IP identifiers and candidate network calls found no generic non-Cloudflare feed wired into ScannerTab. | N/A | Completeness beyond paths inspected is **unverified**; a future inventory should search all modules before declaring the entire app has no further address sources. |

### Provider abstraction / trust model findings

- Main scanner has no provider interface: its built-in CIDRs and scout logic are Cloudflare-specific. It can test custom string lists, but `startScan` does not associate an arbitrary provider with the IP.
- Psiphon has an explicit provider object (`key`, provider ID, names, ranges, provider certificate regex), and its test is bound to provider-specific TLS/real-tunnel semantics.
- `CfEdge`'s test is TCP/TLS/HTTP reachability for a requested Cloudflare hostname; it is not proof that a user's Xray config carries useful traffic. `CloudflareScanner` and the `GtCleanIp`/Arena flows perform later config/protocol-specific tests.
- Validation differs by path. The primary scanner's generated IPs derive from hardcoded CIDRs, while archive strings are passed as custom candidates. `GtCleanIp`'s IPv6 test is colon-only, `CfFamily.isV6` is colon-only, and scanner's shown path does not establish comprehensive IP parsing/bogon filtering before sockets. Psiphon has canonicalization and bogon rejection. Do not silently treat a successful TCP/TLS handshake as enough evidence for a universal clean IP.
- Source attribution is absent from unified scanner archive entries. It exists in Psiphon `Entry` (`provider`, `source`) and in some engine-specific saved state, but those are not unified with scanner results.

---

## 3. Persistence, result combination and network memory

### Scanner archive

`GroupManager` stores `ip_archives` JSON in SharedPreferences. On load it merges every historical archive into one insertion-ordered distinct list, uses `unified_archive` ID, and uses the first nonblank stored date. `mergeIntoUnifiedArchive(ips)` and `replaceUnifiedArchive(ips)` execute under the manager lock; replacement stamps `Last updated: yyyy/MM/dd HH:mm`. It stores address strings only. `ScannerManager.archiveFoundIps(...)` merges successful discovery results; archive health test replacement is a distinct user-confirmed flow.

`CombineEngine` builds every source-node × selected-IP pair. It rewrites URI endpoint and retains the selected port where supplied; `measureHealthy(...)` performs real tests with concurrency 3, drops failures, and keeps successful measured latency. The archive has no saved port, so UI comments in `ScannerTab.kt` explicitly note archive addresses were proven on the scan config's port but archive itself carries no port. Port mismatch is therefore possible when reusing archived IPs for a different config.

### Network identity and caches

`GtCleanIp.networkKey(context)` uses Android active network transport (`wifi`, `cell`, `vpn`, `other`) plus default-route gateway host address, formatted `kind|gateway`; exceptions return `unknown`. This is used by `CfFamily`, Github Tunnel remembered picks, and Arena winner key. It is a local heuristic, not a stable globally unique network ID; collisions, gateway changes, VPN wrapping, and privacy implications are not tested here. `CfEdge` also uses this network key. Scanner archive is global, not network-keyed. No scanner per-network archive or adaptive network profile exists.

`GtStore.cleanIps` persists up to six addresses per network and evicts oldest network records when above 12. It writes timestamp `at`, but its getter returns the IP list without enforcing expiry. `CfFamily`'s single in-memory verdict is per-network and expires at 20 minutes; process restart loses it. `CfEdge` persists good entries by network for two hours (and caches failures in process for 30 minutes). Arena stores one winner per network key in `arena_prefs` and merges winner into global archive.

---

## 4. VPN bypass, network-specific behavior, cost and concurrency

### Routing facts

`ScanPreflight.check(...)` identifies no network, no-data, captive portal, own VPN, or foreign VPN. Its comments and implementation state that this app excludes itself from its own tunnel, so ScannerTab under its own VPN is already outside that tunnel. For another app's VPN it offers the user a choice to pin only the TCP sweep to the underlying non-VPN `Network`.

In `ScannerManager.startScan`, `probeNetwork` is set to `ScanPreflight.underlyingNetwork(appContext)` only when `useRealLine` is true. `CloudflareScanner.tcpProbe(...)` creates sockets through `network.socketFactory` when provided. The source explicitly warns: **only TCP sweep is pinned**; definitive verification runs inside Xray and is not pinned, so its numbers may still describe the foreign VPN path. The UI/preflight comments disclose this limitation. If underlying network discovery returns null, code falls back to default sockets even after `useRealLine` was requested; exact behavior on that race is not separately verified.

### Network-specific selection

Scout uses config-specific address reachability and port. IPv6 route/family is checked as above. `CfFamily.measure` produces per-network family verdict; `preferV6` only returns true when recent real test recorded IPv4 false and IPv6 true. `GtCleanIp` and Arena reuse previous successful picks keyed by the network heuristic. Main scanner's unified archive is not network-keyed and can mix addresses collected on different networks.

### Costs and concurrency: what code tells us vs what it does not

Verified concurrency limits include strategy TCP probe concurrency (capped by manager argument), 32 scout-alive checks, strategy definitive verifier count, 3 combine health tests, and `measureDelay`'s global thread-budget semaphore. The wake lock maximum is 30 minutes. NetworkWatchdog's data probe only occurs after its failure-streak and quiet-time criteria; while starved it rechecks every 5 seconds. These code limits do **not** quantify actual time, bytes, battery, radio wakeups, or data cost.

No network-byte counter, cellular byte cap, per-stage byte estimate, battery measurement, or real hardware concurrency benchmark was found in the files inspected. TCP handshake counts and Xray real-request counts are countable from the pipeline, but bytes per handshake/request and retries at lower layers are not measured here. Treat mobile-data/battery/time costs as **unmeasured**, not as zero or as a known estimate. Health test can run across a large archive with no UI-side count cap verified; this can take longer and perform more tests than a normal discovery run.

---

## 5. Metrics and reusable helpers

### Already measured / persisted now

- TCP average latency, loss rate, jitter, chosen port (`ScanResult`), strategy, and real request delay (despite UI/internal naming `downloadSpeed`).
- Scout alive/TLS/first-request outcome (used to filter/order; no persisted per-IP record found).
- `CfEdge` TCP/TLS/HTTP response latency and per-network verdict; `CfFamily` binary family result; Github Tunnel per-IP real Worker test delay; Arena two-request spread and optional 1 MB download Mbps; Psiphon TLS, real connect and request/test fields.

### Not verified as measured by main scanner

- Full download Mbps or throughput for each scanner IP; packet loss over a long window; repeated stability across minutes/hours; DNS latency/provider; ASN/geo/route; actual bytes per tested address; battery or radio energy; per-IP time-to-first-byte distribution; historical network-specific success rate; subnet-level diversity of scanner winners. Do not reinterpret TCP latency or Xray delay as these metrics.

### Helpers worth reusing

- IP canonicalization / bogon validation: `PsiphonCleanIps.canonical`, `isBogon`, and `expandV4` in `core/tunnel/PsiphonCleanIps.kt` (provider-specific storage should not be copied blindly).
- Config-aware scout and first-request test: `ScanScout.target`, `order`, `alive`.
- Real request / isolated timeout: `CombineEngine.measureDelay`, `measureUri`, and `CloudflareScanner.realDelayTestWith`.
- Network abstraction: `ScanPreflight.underlyingNetwork`, `NetworkWatchdog`, and `GtCleanIp.networkKey` (network identity is heuristic and should be versioned/reviewed).
- Family check/sample: `CfFamily.hasIpv6RouteCached`, `sampleV6`, `measure`, `preferV6`.
- Existing per-source proven edge cache: `CfEdge.good/find/noteGood`, with a clear distinction between edge reachability and full tunnel-data proof.
- Existing scan stop/notification path: `ScannerManager.stopScan` and `IpScanService` foreground notification.

---

## 6. No-code design proposal: staged source funnel

This section is a design proposal only. Proposed integration points refer to existing files and do not imply changes were made.

### 6.1 Pluggable source and evidence record

**Proposal:** Introduce a source contract (conceptual, not implemented) that enumerates candidates lazily and reports stable provider/source IDs, address family, expected protocol/port/SNI, refresh time, terms/safety classification, and whether the source is local, bundled, user-imported, DNS-derived, or remotely fetched. Persist each candidate as an evidence record rather than a string: canonical IP, provider/source ID, first/last seen, network-key version/value, family, tested ports, scout/TCP/real-test outcomes, timestamps, scores, subnet bucket, and user pin/exclusion. Keep source feed metadata separate from candidate evidence.

**Integration points:** `scanner/data/CloudflareScanner.kt` candidate input and result model; `scanner/data/ScanScout.kt` per-source cheap checks; `scanner/data/ScannerManager.kt` orchestration/cancellation; `scanner/data/GroupManager.kt` migration away from IP-only archive; `scanner/ui/ScannerTab.kt` source controls; likely a new repository/data class under `scanner/data/` (file naming to decide at implementation).

**Effort/risk/cost:** Medium-to-high effort because existing archive consumers expect strings and migration must preserve them. Risk: mixing provider semantics or breaking existing consumers; mitigate with versioned storage and legacy adapter. Runtime/cost: source enumeration itself may be local; remote source refresh cost and candidate count are **unmeasured** until selected. Add explicit user opt-in for remote lists and cache/size/time limits.

### 6.2 Funnel stages and cheap-to-expensive order

**Proposal stages:**

1. **Safety/compatibility gate:** canonicalize literal IPs/CIDRs, reject invalid/bogon/local/private ranges and unsupported address forms; bind candidates to provider/protocol/SNI/port compatibility. Do not probe arbitrary supplied hostnames as though they were IPs.
2. **Source gathering:** selected bundled Cloudflare ranges; optional user list; unified legacy archive; network-matched prior successes; optional provider-specific sources. Deduplicate canonical addresses while retaining every source attribution.
3. **Subnet-diverse sampling:** round-robin /24 for IPv4 and provider-specific prefix buckets for IPv6; preserve a small number of proven addresses but cap each subnet's share. Existing `generateIPs` already samples one IPv4 address per /24 block, but it does not preserve source/provenance or use historical subnet scores.
4. **Scout:** route/family availability, config-specific TLS/first-request check, supported-port check, and only then TCP probe. Continue using `ScanScout` rather than treating a generic HTTP/TLS edge as a tunnel result.
5. **Cheap TCP stage:** responsive port/family checks using adaptive bounded concurrency, with progressive depth (one probe first, repeated probes only for candidates likely to matter). Track failed connect versus timeout separately.
6. **Config-real stage:** real Xray request(s), mode-specific repeat count, with successes and failure class attributed to candidate/source/network/config profile.
7. **Stability stage:** re-test top candidates after a short configurable delay and, optionally, on later app use. Store stability separately from a same-session repeated request; do not call the latter long-term stability.
8. **Diversity/scoring:** select a shortlist balancing best measured latency, repeated success, recentness, stability and subnet spread. Scores must be transparent and provider-specific; a Cloudflare edge score must not rank Psiphon/Akamai addresses.
9. **Persistence and review:** save per-network evidence with retention/expiry, preserve source attribution and allow user pin/remove/export. Keep legacy unified archive as a compatibility source until migration is proven.

**Integration points:** `ScanScout.order/alive`; `CloudflareScanner.startScan/tcpProbe`; `ScannerManager.startScan` and archive callbacks; `GroupManager` archive APIs; `CfFamily`; `GtCleanIp`/`ArenaCleanIp` only through adapters where their tests are semantically applicable.

**Effort/risk/cost:** High for end-to-end, Medium for an initial Cloudflare-only staged pipeline. Main risk is “score leakage” across network/config/provider, producing false trust. CPU/network cost increases if all candidates receive repeated/stability tests; progressive screening and explicit deeper-test toggle bound work. Exact runtime/data/battery remains **unmeasured**.

### 6.3 Scoring and stability retest

**Proposal:** Keep a vector of raw evidence, not just one opaque score: last real success time; success/attempt counts; TCP loss/jitter; real request delay distribution (median and tail); port and config shape; source trust; network-key match; family; and subnet. A ranking can be derived per active config/network and shown with component explanations. Expire negative evidence sooner than verified positive evidence; require fresh real test before using stale candidates.

For stability: after initial winners, retest top K after a configurable cool-off (e.g. user-selectable delay, not a hardcoded asserted value), and optionally revalidate on next connection/session. Persist per-run samples with timestamps; mark “stable across sessions” only after genuinely separate sessions. Keep existing `STABLE` mode as current-session multi-probe behavior, not equivalent to cross-session stability.

**Integration points:** result model in `CloudflareScanner.kt`; manager archive/persistence `GroupManager.kt`; state and UI `ScannerManager.kt`/`ScannerTab.kt`; reuse `CombineEngine.measureDelay`.

**Effort/risk/cost:** Medium. Risk of stale scores and misleading single-number rankings; expose raw evidence and age. Retest doubles or multiplies the real-request work for retested IPs; total bytes/time/battery are **unmeasured** and should be budgeted/configurable.

### 6.4 Per-network memory and subnet diversity

**Proposal:** Version the network identity key and store a privacy-minimal local fingerprint (transport + stable attributes available to the app); avoid treating gateway alone as an identity guarantee. Keep per-network evidence isolated, support “forget this network,” and never upload network identifiers. For mobile transitions, detect active-network changes and either pause/re-key or clearly continue under the new network rather than writing mixed evidence.

For diversity, enforce a configurable maximum per IPv4 /24 and IPv6 prefix bucket in the selected winners; maintain a handful of top verified candidates per bucket and avoid spending the full budget repeatedly within one known-poor subnet. Keep random exploration so previously scored ranges can recover.

**Integration points:** `GtCleanIp.networkKey` / `CfFamily.networkKey`, `GroupManager`, `ScannerManager`, `NetworkWatchdog`, source scoring layer.

**Effort/risk/cost:** Medium; risk includes collisions, privacy sensitivity, and network-key churn. Storage is modest in principle but unmeasured at real archive scale. Diversity may exclude a uniquely good address if buckets are too coarse; expose an “all best latency” versus “diverse set” preference.

### 6.5 Adaptive concurrency, mobile-data cap, progress and cancellation

**Proposal:** Add staged worker limits (TCP, scout, real Xray) that start conservatively and increase/decrease based on observed timeouts, queue depth, device thermal/battery state where available, and network type. Add a user-set byte cap only if stage-level bytes can be measured reliably; otherwise present a request-count/time budget and label actual bytes unmeasured. For a hard data cap, instrument traffic per stage (or use a defensible network accounting mechanism) before claiming enforcement.

Progress should show stage, candidates enumerated, candidate count by source/family, TCP responders, scout survivors, real tests attempted/succeeded, estimated remaining work only when derived from observed rates, and a stop/cancel action. Keep the current foreground notification and watchdog pause behavior. Cancellation must close channels, socket work and Xray measurement requests where possible; `measureDelay` may abandon a JNI thread and currently does not prove immediate core cancellation.

**Integration points:** `ScanStrategy.kt` (policy), `CloudflareScanner.kt` pipeline/stats, `ScannerManager.kt` lifecycle/state, `NetworkWatchdog.kt`, `IpScanService.kt`, `ScannerTab.kt` progress and controls, `CombineEngine.kt` measurement cancellation.

**Effort/risk/cost:** Medium-to-high. Adaptive behavior can make results less reproducible; include effective limits in the report/export. A real byte cap is high-risk until accounting is validated. Data/time/battery savings are not predictable from existing code and require device/network profiling.

### 6.6 VPN bypass warning and flow

**Proposal:** Preserve current behavior and make the limitation impossible to miss: distinguish “scan through current route” from “TCP probes pinned to underlying network; real Xray verification may still traverse the VPN.” If a foreign VPN is present and no underlying network is available, offer cancel or continue with explicit “results describe VPN route” wording. Show whether own-app VPN bypass applies. During scan, detect route changes and invalidate or separate evidence gathered before/after the switch.

**Integration points:** `ScanPreflight.kt`, `ScannerTab.kt` preflight dialog and pinned status, `ScannerManager.kt` `probeNetwork` setup, `CloudflareScanner.kt` stage status.

**Effort/risk/cost:** Low-to-medium; routing is subtle and false assurance is the main risk. No extra scan requests beyond network-change checks; latency/battery cost unmeasured.

### 6.7 Source safety, quality and Dusk UI

**Proposal:** Source descriptors declare allowed protocols/ports, provider association, address-family support, validation rules, remote URL and refresh interval if any, license/trust note, and maximum candidate count. Remote source fetching should use HTTPS, strict content/size/time bounds, canonical parsing, CIDR expansion caps, redirect policy, cache TTL, and visible last-refresh/fallback state; do not execute source-provided code or accept arbitrary hostnames. Keep imported user lists local by default. Every result retains all contributing source IDs; quality metrics include candidate yield, TCP survival, real-test survival, recent stability and duplicate rate, segmented by network/config/provider. Never infer trust solely from community popularity or a TLS response.

Dusk-themed Scanner UI proposal: collapsible “Candidate sources” card with bundled Cloudflare IPv4/IPv6, saved archive, per-network remembered winners, user-import list, and provider-compatible optional sources; toggles, candidate caps, last refresh, provenance and privacy explanation. Put mode controls into progressive detail (Fast / Balanced / Stable), and show mobile-data caution plus a “Wi-Fi only”/confirmation option if Android's network type is available. Add import/paste with validation summary; do not silently mutate global archive on import. Retain current target/test limit but rename to clarify the number is definitive real tests, not total candidates.

**Relevance of non-Cloudflare sources:** Main Scanner currently selects Cloudflare ranges and tests them with a Cloudflare-fronted config path. Non-Cloudflare CDN candidates make sense only if the selected config's actual dialed edge/provider is that CDN (as Psiphon does by provider ID and certificate; Akamai/Fastly in that implementation). No evidence was found that substituting arbitrary Akamai/Fastly addresses into current ScannerTab configs preserves SNI, certificate, tunnel protocol or provider behavior. Non-CF sources should be separate provider adapters and gated by config metadata; otherwise mark them unsupported, not “extra candidates.”

**Integration points:** provider/source model and fetcher under `scanner/data/`; validators shared carefully with `PsiphonCleanIps`; scanner archive migration `GroupManager.kt`; settings/progress/source panels in `ScannerTab.kt` and localized strings/theme resources.

**Effort/risk/cost:** Medium for bundled/user-import sources, high for remote pluggable feeds and provider-aware real tests. Risks: malicious/oversized lists, stale or poisoned data, privacy, parser bugs, and false provider attribution. Local parsing cost is small but not measured; remote refresh and probes consume additional data/time, presently **unmeasured**. Require opt-in, caps and transparent attribution.

---

## 7. Recommended build order

1. **Instrumentation and truth labels first:** separate TCP latency from real-request latency in model/UI; expose stage counters and source IDs; instrument measured bytes/time where technically reliable. No new sources yet.
2. **Validation and provenance:** canonical address type, bogon policy, provider/family/port attribution, and versioned evidence model; migrate unified archive with a backward-compatible reader and export/rollback tests.
3. **Per-network evidence:** versioned network key, network-change handling, local forget controls, and separate global legacy archive. Avoid remote sync.
4. **Cloudflare-only funnel:** retain existing bundled v4/v6 sources; formalize candidate -> scout -> TCP -> real test -> stability stages, dedupe, subnet diversity, bounded adaptive concurrency and cancellation.
5. **Cost-aware UI:** clearer scan modes, request/time limits, notification progress and VPN-routing warning; only offer a byte cap after measurement proves enforceability.
6. **User import:** paste/file candidate input with strict parsing and preview, initially Cloudflare IPs only; explicit choice to test and explicit choice to save.
7. **Provider adapters:** only add Akamai/Fastly or other CDN sources when a real app config uses that provider and an appropriate protocol-specific end-to-end test exists. Reuse Psiphon provider semantics only for Psiphon.
8. **Stability and quality UI:** cross-session retest, per-network/source yield metrics, subnet diversity controls, stale-evidence management, then consider remote source registry with opt-in and secure refresh policy.

## 8. Suggested UI settings

- Scan purpose: **Fast**, **Balanced**, **Stable across this run** (avoid implying cross-session stability unless implemented).
- Candidate sources: built-in Cloudflare IPv4, IPv6 when available, saved archive, this-network winners, user list; provider-compatible sources only when config supports them.
- Candidate cap and real-test cap separately; optional delayed stability retest count.
- Network: current route / underlying-route TCP-only option; explicit foreign-VPN verification limitation; Wi-Fi-only / mobile-data confirmation.
- Work limits: maximum elapsed time, concurrency profile, stop target; true bytes cap only when measured. Display “data usage not measured” until instrumentation exists.
- Persistence: save results, retain per network, forget network, export results with source/test timestamps; imported items remain separate until user chooses save.
- Progress: stage-by-stage counts; cancellation; clear distinction between “TCP open,” “config scout passed,” and “real tunnel request succeeded.”

## 9. Principal risks and open questions

### Risks

- Hardcoded range/prefix lists can drift; current main scanner does not show a dynamic refresh path.
- Scanner archive loses provenance, port, test time, network identity, and score; reusing it can create stale or semantically mismatched tests.
- TCP/TLS edge reachability is not the same as useful tunnel traffic; only the config-specific real request is authoritative for the selected config.
- Foreign VPN bypass is partial (TCP stage only); users can mistake results for real-line verification.
- Archive health test is exhaustive and no data/time cap is verified; it may have large user-visible cost.
- `measureDelay` timeout bounds waiting but may leave a blocked JNI thread alive until the core returns; cancellation/byte effects are not fully bounded by the coroutine timeout.
- Network-key heuristic (`transport|gateway`) can collide/change and deserves privacy review.
- Adding remote lists without strict size, parsing, source attribution and opt-in controls risks malicious input, stale addresses and uncontrolled data use.

### Open questions (not answered by inspected code)

1. What upstream source and review policy should maintain `CloudflareScanner.DEFAULT_RANGES` and `CfFamily.V6_PREFIXES`? Should the app use Cloudflare's official IP-list endpoint, and how should offline/stale fallback be governed?
2. Which exact scanner configs and products should count as eligible for a non-Cloudflare provider source? Is Psiphon the only current shipped Akamai/Fastly consumer that needs those ranges?
3. What is the intended privacy boundary for per-network keys and result retention, and should network changes invalidate an in-progress scan?
4. What are measured per-stage bytes, wall-clock distributions and battery impact across representative Wi-Fi/cellular devices? What user cap is meaningful and enforceable?
5. Should user-imported addresses be allowed in the main Scanner tab, and which literal/CIDR scope, maximum expansion, and export behavior are acceptable?
6. What retention/expiry should apply to a previously real-tested address, and should old archives be automatically health-tested or only on explicit user action?
7. Can the isolated Xray measurement process expose cancellation/actual network accounting, or must tests be treated as timed waits with potentially lingering work?
8. How should scanner selection interact with `CfEdge`, `GtCleanIp`, Arena and Psiphon so that each product retains its own protocol-specific proof while sharing only safe raw candidate metadata?

---

## Verification boundaries

This is a code-path report, not a runtime validation. No claim is made about actual data consumption, battery, elapsed scan duration, real provider reachability, measured range freshness, or performance on any carrier/device. Where source provenance/update dates, full app-wide source completeness, or runtime behavior are not explicit in inspected code, this report marks them **unverified** rather than infer them.
