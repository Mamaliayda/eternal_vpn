# SNI Fragmentation engine and censorship-resilience audit

> **Read this as a historical audit, not a description of the current tree.** Most sections below analyze an older native `librstaspoof.so` implementation and contain superseded file paths, method names, and conclusions. The current implementation in this checkout is the Kotlin `SniFrontEngine` described in the correction below. It changes ClientHello write boundaries / TLS records, does not rewrite SNI, and cannot guarantee separate network packets or censorship bypass. The historical APK provenance findings below remain historical evidence only; no current APK was built in this workspace.

**Scope:** source inspection only; no device, carrier, packet-capture, or live-network tests were run for this report. Findings below describe the checkout at the time of each dated section, not guaranteed runtime behavior. Source comments that describe field measurements are identified as claims recorded by the code author, not independently reproduced evidence.


> **Current-checkout correction:** The following native-binary audit is historical and was written for an older `RstaSpoofManager` that launched `librstaspoof.so`. The current worktree replaces that dependency with the in-app Kotlin `SniFrontEngine`; no RSTA `.so` is required for this implementation. Sections below that say the current front fails because `librstaspoof.so` is missing, describe native process flags, or claim that no code changes were made are superseded. The current Kotlin relay only forwards the original ClientHello and applies TCP write/TLS-record fragmentation; it does **not** rewrite SNI, inject raw packets, or manipulate TTL. Those limitations are deliberate, and the UI/report must not describe it as true SNI forgery or as guaranteed packet fragmentation.
>
> **Current implementation/build status:** the current tree includes a loopback-only relay, managed client/upstream socket closure, `VpnService.protect()` for the upstream, full-flight TLS parsing with byte-preserving fallback, and JVM socket/parser tests. This follow-up tightens successful-only listener claims, failed-acquire cleanup, profile-restart socket reuse, and stop ordering. The JUnit suite and APK build have not yet run in this workspace: Java/Gradle Android toolchain is unavailable. No new version should be tagged or presented as built until CI/Gradle and device-level tests pass.

## Executive summary

**Current tree:** SNI is a two-part connection: the Kotlin `SniFrontEngine` listens on loopback `127.0.0.1:40443`, then the Xray-based VPN service dials a generated config that points at it. The relay protects its upstream socket from the app VPN, buffers the initial TLS ClientHello, and applies a supported write/TLS-record strategy. It does not rewrite the config's SNI, inject raw packets, or use TTL tricks. ClientHello writes may be coalesced into TCP packets, so this is not a guarantee of packet fragmentation or filtering bypass. The UI offers route TLS-handshake measurements, config-through-front tests, strategy selection, and a separate direct ECH path.

**Historical native packaging finding (from the older audit):** at that time, `RstaSpoofManager` expected `${nativeLibraryDir}/librstaspoof.so`, but no `.so` was found in the inspected tree or the cited CI APKs. That finding does not describe the current Kotlin implementation and must not be used to infer its runtime readiness. The current Kotlin tests and APK build remain unexecuted here because Java and Android SDK tools are absent.

The app has multiple transport implementations and local VPN infrastructure, but it is not a demonstrated domestic-only or total-cutoff system. SNI's route and config tests require successful external connections; its config builder needs eligible configs already stored locally; ECH still requires a working path to a Cloudflare edge and the remote endpoint. Store feeds, cloud account operations, and several discovery/scanner paths use remote URLs. No code can make an actually unavailable external path available merely by switching fragmentation strategy. The repository does not establish a working offline bootstrap, local independent relay, or success guarantee under a complete international cut-off.

## 1. SNI engine architecture

### 1.1 Local front and process lifecycle

`app/src/main/java/com/mlmvpn/scanner/engines/rstaspoof/RstaSpoofManager.kt`

- `LISTEN_HOST` / `LISTEN_PORT` are `127.0.0.1` and `40443` (lines 18–19).
- `startLocked(context, connectIp, connectPort, fakeSni, profileId)` (144 onward) first stops any existing child process, resolves `librstaspoof.so` from `applicationInfo.nativeLibraryDir`, and returns after logging `FATAL: Binary not found` if it is absent (155–159).
- Its command line includes `-listen 127.0.0.1:40443`, `-connect <route-ip>:<port>`, and `-sni <fake-name>`, followed by profile flags (170–177). It uses `ProcessBuilder` (around 182) and writes `filesDir/rstaspoof.log` plus Android Logcat messages (163–168, 180 onward). A reader thread copies child output into Logcat and the file (around 224 onward).
- Startup sleeps 200 ms and checks process liveness, then checks the listening socket. If the port is closed it logs a warning but still assigns `isRunningFlow.value = true` (around 192–217). Thus the manager's flow alone is not a reliable listener-ready signal. `MyVpnService` later performs another `isPortOpen("127.0.0.1", 40443, 1000)` check before starting the SNI core (1037–1045).
- `acquire()` / `release()` maintain an atomic holder count; the last release stops the process (264–286). `ensureRunning()` runs via `runBlocking` while holding `lifecycleMutex` (424–449). `restart()` serializes teardown/restart (303 onward). A caller that blocks while holding or waiting for lifecycle work can therefore delay other front lifecycle actions.
- Default route is `188.114.98.0:443`, default fake SNI `security.vercel.com`, and default profile `combined` (108, 382–385). Stored route/profile preferences and in-memory last-used values are both involved (340–385, 433–447).

**Packaging evidence:** `app/build.gradle` sets ABI filters `arm64-v8a` and `armeabi-v7a` and legacy JNI library packaging (lines 21–33), but `find app/src/main/jniLibs app/libs` in this checkout found only `app/libs/psiphontunnel-2.0.39-ns.aar`; no RSTA shared object. This is a source-tree observation, not a definitive inspection of any separately produced APK or generated artifact.

### 1.2 Techniques and profiles

`RstaSpoofManager.SpoofProfile`, `SpoofProfile.args()`, `PROFILES`, and `DEFAULT_PROFILE` (57–115) describe 14 profile combinations. The choices include `combined`, fragment mode with `chunk`, `record_frag`, `half`, `sni_split`, fake-SNI variants, `-no-raw`, TTL trick, and delay variants. Comments describe `sni_split` / other strategies, `-fragment-delay`, raw-socket/root behavior, and TTL behavior (21–55); those are code comments and command-line configuration, not independent proof of how the native program behaves on a given Android device or network.

The same comments contain a table of field results and say `combined` failed on one carrier while several fragment profiles succeeded. The UI's automatic ladder (see §2.3) probes a subset of configs, tries the stored setup and then other profiles, and remembers the method that produced a positive test. These code comments' reported measurements are **unverified in this investigation**.

### 1.3 Config identification, conversion, and ECH

`app/src/main/java/com/mlmvpn/scanner/engines/rstaspoof/SniSession.kt`:

- `isSniUri()` / `isSniNode()` classify a config by parsed destination exactly `127.0.0.1:40443`, not by folder label (45–66).
- `CLOUD_PANELS` is `BPB`, `EDG`, `NHN`, `MLM`; `isConvertible()` additionally excludes protected nodes and already-SNI nodes (84–90). The source comments explain that generated configs retain the original remote host while routing through the selected front; eligibility is restricted to these Cloudflare-worker panels (68–83).
- `configs()` reads the local `NodeManager` list and filters configs (112–117). `SniBuildPage` also builds from local `NodeManager` groups, selects eligible nodes, calls `spoofToSni`, de-duplicates and saves generated configs locally (SniConfigPages.kt, 436–458 and 509–532). This build flow does not itself fetch missing nodes.
- `connect()` persists the chosen route and uses `SafeStart.service` to start `MyVpnService` with `NODE_URI`, `NODE_ID`, SNI MTU profile, proxy-mode and local-port extras (SniSession.kt, 133–151). `disconnect()` asks the service to stop and then calls `RstaSpoofManager.stop()` (160–164).

`app/src/main/java/com/mlmvpn/scanner/engines/rstaspoof/SniEch.kt`:

- `enabled()` / `set()` store a boolean preference `sni_method_ech` (28–33). No user-facing toggle was found on the SNI Fragmentation screen in the reviewed UI; the automatic measurement flow enables/disables it based on results.
- `edgeFor()` uses the chosen route address if recognized as Cloudflare, otherwise a locally known good edge, otherwise hard-coded `188.114.98.0` (35–39). Whether a given edge is reachable is not verified by this source choice.
- `direct()` requires a local-front config and a nonblank host, then changes destination to the selected edge on port 443 and sets `CfShape.ECH_DEFAULT` (41–50). This is a direct-ECH config transformation, not a separate SNI-fragmentation profile. Runtime success is not proven by construction alone.

`MyVpnService` also applies an ECH transformation to Cloudflare VLESS configs if the preference is enabled (around 982–987); that path is distinct from the local front. Other ECH handling is in the app's Cloudflare strategy code, but this report does not claim every engine supports ECH.

## 2. SNI screen, controls, connect, and measurement

### 2.1 Screen state and connect

`app/src/main/java/com/mlmvpn/scanner/ui/emergency/EmergencyLevel3Screen.kt`:

- `EmergencyLevel3Screen()` observes `MyVpnService.connectionPhaseFlow`, connected node ID, and the front-running flow (186–213). It marks the dial as connected only when the connected ID belongs to the current SNI config list and the service phase is `CONNECTED`.
- The screen's visible controls include selected SNI config, **Measure configs**, **Build configs**, route scan, route rows, and the connect/disconnect dial (247–315, 795–864). It shows selected config, fake SNI, edge IP:port, and loopback entry while connected (753–790).
- `connect()` checks for a config, wraps the action in `ScanGuard`, calls `VpnService.prepare(context)`, launches the Android VPN consent activity when needed, and starts the session only when consent returns OK (267–284). `startNow()` calls `SniSession.connect()` with chosen route (248–258). Thus initial VPN authorization is not silently bypassed.
- Selecting a different route persists it through `RstaSpoofManager.setRoute()` and, if connected, disconnects, waits 400 ms and reconnects (301–315).
- `SniConfigPages.kt` exposes sorting, delay display, delete-one, delete-dead, delete-all (two-step confirmation), and paging the config list in batches of 150 (111–120, 135–185, 193–239). `SniBuildPage` lets the user select all eligible configs or a source group, then builds and saves deduplicated loopback configs (436–458, 478–533).

### 2.2 Entry-point route scan

`scanRoutesNow()` (EmergencyLevel3Screen.kt, 324–348) calls `tlsPing()` concurrently for every route, sorts positive values first, and adopts the fastest route only if at least one answered. `scanRoutes()` prevents overlapping scans and resets its spinner in `finally` (359–369).

`tlsPing()` is defined in `app/src/main/java/com/mlmvpn/scanner/ui/NodesTab.kt` (1843–1867). It opens a TCP socket, asks `MyVpnService.instance?.protect(socket)`, uses 3-second connect/read timeouts, sets TLS SNI, runs `startHandshake()` and returns elapsed handshake time; exceptions map to `-1`. This measures TCP+TLS handshake to an edge/name pair, not an HTTP request, proxy transaction, or proof that the generated SNI config carries usable traffic. It also attempts `protect` only when the service instance exists; outside an active service that call is absent by code inspection.

### 2.3 Config measurement and profile selection

`measureConfigs()` (EmergencyLevel3Screen.kt, 381 onward) runs route scanning first, then calls `setRoute()` and `RstaSpoofManager.acquire()` before measuring configs. It uses `CombineEngine.measureUri()` for a real config request (444–480), not just a socket-connect check. It probes at most two configs, with a 20,000 ms timeout and no retry for each probe attempt (501–515, 520–535). If the stored method / ECH did not answer, it iterates the 14-profile list (skipping the original profile), calls `setProfile()` and `restart()`, and re-probes (535–559). If a method answers, it stores whether ECH was the winning method, then runs a full config pass if needed and selects the fastest positive result (562–575). Per-config pass has a concurrency semaphore of two and, on the full pass, a second request when the first returns nonpositive (444–480). The front claim is released in a `finally` block, including cancellation (576–589).

**Cost implication from code:** each profile probe can issue up to two config requests, each with a 20-second timeout, and the full measurement can issue two attempts per config. The exact worst-case duration depends on `CombineEngine.measureUri()` internals, cancellation, and actual response timings and is **unverified**; it can plainly be a long, network-intensive operation. There is no source-level estimate of bytes transferred per request.

The SNI UI contains no guarantee that the selected edge/profile will stay available after measurement; the evidence is a recent measurement result stored in UI state/preferences.

## 3. Startup-stuck and failure paths verified in code

These are possible source-level causes, not a claim that each has been observed on a device:

1. **Missing RSTA executable:** `startLocked()` logs fatal and returns when `librstaspoof.so` is absent (RstaSpoofManager.kt, 155–159). The current checkout lacks that file in inspected source locations. `MyVpnService` should receive `acquire()==false` and stop the SNI connect at 1030–1035.
2. **False front-running state:** after a failed listener check, `startLocked()` logs CLOSED but still sets the manager flow true (RstaSpoofManager.kt, around 205–217). The service's subsequent explicit port test catches this for its SNI connect, but UI observers of the manager flow alone may briefly say the front is up.
3. **Long profile ladder / probes:** the measurement ladder can serially try profiles and uses 20-second request budgets (EmergencyLevel3Screen.kt, 501–567). An operation that is slow or blocked can look stuck for a long time, although `finally` resets `isMeasuring` after the coroutine finishes (576–589). Cancellation/behavior inside `CombineEngine.measureUri()` was not traced here.
4. **Service enters CONNECTING before processing:** `MyVpnService.onStartCommand()` sets `Phase.CONNECTING` before reading `NODE_URI` (around 351–377). If URI is absent, the function returns `START_NOT_STICKY` at 377 without resetting phase in that branch. That is a concrete state-cleanup gap which can leave callers observing CONNECTING until some other lifecycle event resets it.
5. **VPN interface setup failure:** `setupVpn()` builds the `VpnService.Builder` and calls `builder.establish()` (MyVpnService.kt, 1201–1354). Its catch logs an error, but the inspected function does not return a Boolean to its caller. Caller behavior and each engine's response to a null descriptor need to be checked per path; source here does not prove a single universal failure result.
6. **Android foreground/background and battery restrictions:** the manifest declares `INTERNET`, network state, foreground-service, special-use FGS, notification and wake-lock permissions (AndroidManifest.xml, 5–13). VPN services are declared with `BIND_VPN_SERVICE`, and the primary service has the VPN intent filter (70–78). The inspected SNI service itself and its exact foreground notification startup path should be audited against the installed Android/OEM version before attributing a hang to a platform restriction. `targetSdk 34`, `minSdk 24` are in app/build.gradle (12–19). This source audit did not exercise Android 14+ FGS start limits, user notification denial, OEM task killers, or battery saver.

## 4. VPN conflicts and Android constraints

- Android VPN authorization is explicitly requested on the screen through `VpnService.prepare()` (EmergencyLevel3Screen.kt, 276–280). This is the platform user-consent flow, not automatic permission.
- `MyVpnService.setupVpn()` calls `Builder.establish()` (MyVpnService.kt, 1213 onward, 1351). The manifest separately declares the primary Xray `MyVpnService`, AmneziaWG's backend VPN service, and a distinct `TunnelVpnService` for MASQUE/WireGuard/WARP-on-WARP/Psiphon/Tor (manifest, 70–109 and 474–493). Manifest comments state these VPN stacks are mutually exclusive and have separate lifecycles. `TunnelExclusion`/the runtime enforcement was not inspected in enough detail to report exact conflict UX; the fact that Android allows only one active VPN interface for an app/device context makes concurrent VPN-based engines a design conflict, not simultaneous independent device tunnels.
- Local front and TLS route testing are separate TCP sockets. `tlsPing()` tries `VpnService.protect()` when a service exists (NodesTab.kt, 1845–1850). The RSTA child process is not a declared Android `VpnService`; how its native sockets interact with an established VPN is **unverified** from the wrapper source alone.
- Network permissions do not override captive portals, carrier blocks, DNS interference, a device's always-on/lockdown VPN, another active VPN, airplane mode, or unavailable upstream. Device/OEM-specific behavior is unverified.
- ABI filters target only `arm64-v8a` and `armeabi-v7a` (app/build.gradle, 21–25); x86/x86_64 builds are not configured by this file. The RSTA binary's actual ABI and packaging remain unverified because it is absent from this checkout.

## 5. Dependencies, logs, and stored state

- The SNI wrapper's native executable is a hard runtime dependency; the Kotlin wrapper does not implement fragmentation itself (RstaSpoofManager.kt, 155–177).
- Gradle includes AndroidX, Compose, OkHttp, coroutines, Gson, JSON, AmneziaWG and local AARs (app/build.gradle, 130–255). The SNI path's config requests use `CombineEngine.measureUri()`; exact transitive engine/native code behavior was not fully traced here.
- Logs: `RstaSpoofManager` writes `filesDir/rstaspoof.log` and emits Logcat; measurement emits `SniMeasure` Logcat events (`EmergencyLevel3Screen.kt`, 393 onward); VPN setup/connection uses `MyVpnService` Logcat. Whether log rotation, crash-upload, or user export applies to RSTA logs was not established.
- Preferences persist `rsta_connect_ip`, `rsta_connect_port`, `rsta_fake_sni`, `rsta_profile`, and `sni_method_ech`; selected config uses `sni_selected_config_id` (RstaSpoofManager.kt, 340–384; SniEch.kt, 23–33; EmergencyLevel3Screen.kt, 874). SNI configs are stored with the app's local node list (`NodeManager`), not generated afresh from a server at connect time.

## 6. Whole-app resilience capability audit

This is an implementation inventory, not an endorsement or proof of effectiveness. Relevant source families found include:

- Xray/VLESS and Cloudflare-oriented flows: `MyVpnService.kt`, `engines/cfnet`, `engines/gst`, `engines/flux`, `engines/arena`, `engines/github`, `engines/mae`, `engines/proton`, `engines/windscribe`, `engines/outline`, `engines/vpngate`, and associated adapters. Some use ordinary VPN/TUN paths and some have dedicated proxy/carrier services. Runtime availability and success vary by remote endpoint and configuration.
- Distinct transport implementations: `core/tunnel/TunnelVpnService.kt` plus tunnel engines for Aether, Geph, Lantern, and UrNetwork; scanner-side engines include Psiphon/Tor adapters, AmneziaWG, SoftEther, Telegram proxy/bridge, and other listed protocol integrations. Their source files establish code paths exist; they do not establish that servers, credentials, binaries, or networks are available in a cut-off.
- Local and deployment tooling: `StoreCatalog.kt`, `StoreManager.kt`, cloud/account/deployer code, scanner and discovery classes, node lists, widgets, backup/restore, and config-building tools. These can help prepare or manage connections but many paths reference external HTTPS endpoints. For example, `StoreCatalog.kt` has external Geph download bases (around 111–117); `CloudManager.kt` contains Cloudflare API URLs; scanner code references Google and speed-test hosts. This establishes online dependencies in those flows, not that every app feature needs them at runtime.
- Device-level routing: `MyVpnService.setupVpn()` uses `VpnService.Builder`, full/split/app routing, DNS and IPv4/IPv6 configuration (MyVpnService.kt, 1201–1354); `TunnelVpnService` is a separate VPN service. `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, and notification permissions are present (manifest, 5–18). A boot receiver exists for user-requested tunnel restoration (manifest, 495–504). These are useful resilience primitives, but they do not defeat Android policy or OEM power management.

### Domestic-only / full international cut-off assessment

**Domestic-only:** no source evidence found of a designated domestic relay/control plane or a comprehensive domestic endpoint catalogue sufficient to guarantee a connection. SNI's hard-coded fallback is a Cloudflare address, the route table contains public edge addresses and fake hostnames, and generated configs preserve remote worker endpoints. That is an external-service design, not a domestic-only design. The `SmartIranRoute` code can route selected Iranian ranges outside a VPN in supported paths, but bypass routing is not an Internet exit or a censorship-resistant connection by itself.

**Full international cut-off:** not ready as a guaranteed capability on source evidence. Any SNI path needs both an accessible edge and a reachable endpoint; the direct ECH alternative also dials a Cloudflare edge. Online stores, account APIs, fresh subscriptions, remote scanners and external relays cannot be assumed available if international links are cut. Existing locally saved configs, downloaded engines and cached values could still be useful if a reachable relay is already available, but whether any such domestic relay exists, has capacity, or remains reachable is **unverified**. The report does not infer that code-defined endpoints are alive or that a national network condition has a particular outcome.

## 7. No-code design proposal (integration points only)

| Proposal | Likely integration files | Effort | Risk | Data / battery cost |
|---|---|---:|---|---|
| Make an **offline readiness inventory** before emergency use: validate SNI executable per ABI, list locally cached configs/endpoints and engine assets, and show explicit “not installed / no cached config / last tested” states. Do not claim a path is ready just because a process launched. | `app/src/main/java/com/mlmvpn/scanner/engines/rstaspoof/RstaSpoofManager.kt`; `SniSession.kt`; `EmergencyLevel3Screen.kt`; store/backup UI; Gradle packaging checks | Medium | Medium: stale readiness data; accidentally exposing endpoints or secrets | Negligible ongoing; one local inventory, no network required |
| Separate “front process alive”, “listener accepting”, “upstream route handshake”, and “config data response” states and time each stage. Clear service phase on every early return and bound/cancel every probe. | `MyVpnService.kt`; `RstaSpoofManager.kt`; `EmergencyLevel3Screen.kt`; measurement helper around `CombineEngine.measureUri()` | Medium | Medium: concurrency/lifecycle regressions; a probe can still be blocked by OS/network | Small when connecting; measurement consumes connection attempts and radio wake time |
| Add a user-invoked, bounded resilience run with a small representative config set, serialized route/profile attempts, early stop on verified data, and a hard total time/budget. Persist result timestamp and network identity conservatively; never label a TLS handshake as successful tunnel traffic. | `EmergencyLevel3Screen.kt`; `RstaSpoofManager.kt`; `SniEch.kt`; `CombineEngine` measurement path | Medium | High: probing many candidates can trigger throttling or server defenses; route/profile results can go stale | Moderate data and battery; bounded by strict attempt/time limits |
| Offline bootstrap package: allow signed, versioned config/engine bundles and instructions to be imported over file/QR/local network, with integrity checks and clear expiry/compatibility. Ensure backup/export includes user-owned configs without exporting secrets by default. | `StoreManager.kt`, `StoreCatalog.kt`, `NodeManager`/backup paths, `SniConfigPages.kt`, `app/build.gradle`, manifest/FileProvider | High | High: supply-chain, stale/malicious config, ABI mismatch, credential leakage | One-time package download/copy; negligible idle cost |
| Domestic relay readiness should be a separate infrastructure decision, not a UI promise: identify operator-approved reachable relay locations, ownership, capacity, DNS/IP rotation, key distribution, abuse handling and maintenance, then add a generic endpoint model only after the service exists. | New endpoint/provider model plus `VpnConfig` and relevant engine adapters; `StoreCatalog.kt` only if a real offline-safe distribution path exists | Very high; depends on external infrastructure | Very high: legal/safety, blocking, availability, abuse, and key compromise | Relay traffic costs are workload-dependent; keep-alives/health checks cost battery and data |
| Add a source/build verification that the RSTA executable exists for each supported ABI and is present in produced APKs; fail loudly rather than shipping a broken SNI entry. | `app/build.gradle`; CI/build verification; release packaging | Low–medium | Low–medium: source/build packaging changes may affect releases | None at runtime |

**No-code boundary:** this task makes no code or build-file changes. The items above are proposals, not claims of implementation.

## 8. Recommended build order

1. **Confirm the artifact:** inspect actual release/universal and ABI-split APK contents for `librstaspoof.so`; until confirmed, treat SNI native availability as unknown (the file is absent in the inspected checkout).
2. **Fix observability and cleanup design first:** distinguish process/listener/route/config stages, clear `CONNECTING` on early exits, and time-bound operations. This reduces “stuck” ambiguity before adding more attempts.
3. **Set a strict measurement budget:** representative probes, total cap, cancellation, and reliable cleanup; show clearly that route TLS latency differs from tunnel data success.
4. **Prepare offline assets and user configs:** signed import/export, integrity/ABI checks, and explicit freshness/readiness. Keep sensitive credentials out of shared exports unless the user explicitly chooses them.
5. **Only then assess domestic relay architecture:** validate actual reachability, governance, operational capacity, and safe distribution with appropriate real-world tests. Do not market “full cut-off readiness” before those prerequisites exist.

## 9. Risks and open questions

- Does any release artifact include `librstaspoof.so` for both configured ABIs? What is its source, license, build provenance, and exact command-line behavior? **Unverified.**
- What do `CombineEngine.measureUri()` and the native RSTA implementation do on DNS failure, captive portals, packet loss, cancellation, process death, and multiple simultaneous calls? Not fully traced or exercised.
- Does every entry point that starts `MyVpnService` call `VpnService.prepare()` first, including widgets and quick settings? The SNI screen does; this was not proven for every caller.
- What exact foreground-service startup and notification behavior applies to the SNI/Xray service under Android 14+ and manufacturer-specific battery controls? Manifest permissions/types alone do not answer this.
- How does `TunnelExclusion` arbitrate every VPN-based engine with an already-active Android VPN, lockdown mode, or always-on provider? Exact behavior not verified here.
- Are the hard-coded IPs, hostnames, Cloudflare ECH configuration, and eligible worker configs still reachable and permitted on a target network? No live check was performed.
- Is there a real, tested domestic relay, offline config distribution channel, or local peering arrangement? **Unverified / no evidence found in this source review.**
- What are measured bytes, energy use, and false-negative rates for the full 14-profile/config ladder across devices and networks? Not measured in this investigation.

## Source paths reviewed

- `app/src/main/java/com/mlmvpn/scanner/engines/rstaspoof/RstaSpoofManager.kt`
- `app/src/main/java/com/mlmvpn/scanner/engines/rstaspoof/SniSession.kt`
- `app/src/main/java/com/mlmvpn/scanner/engines/rstaspoof/SniEch.kt`
- `app/src/main/java/com/mlmvpn/scanner/ui/emergency/EmergencyLevel3Screen.kt`
- `app/src/main/java/com/mlmvpn/scanner/ui/emergency/SniConfigPages.kt`
- `app/src/main/java/com/mlmvpn/scanner/ui/NodesTab.kt`
- `app/src/main/java/com/mlmvpn/scanner/MyVpnService.kt`
- `app/src/main/AndroidManifest.xml`
- `app/build.gradle`
- `app/src/main/java/com/mlmvpn/scanner/store/StoreCatalog.kt`
- `app/src/main/java/com/mlmvpn/scanner/data/CloudManager.kt`
- Engine source inventory under `app/src/main/java/com/mlmvpn/core/` and `app/src/main/java/com/mlmvpn/scanner/engines/`

## Follow-up: APK verification and provenance (2026-11-30)

### CI APK contents

Added an `unzip -l` inspection to both GitHub workflows. For each generated APK it searches for `lib/<abi>/librstaspoof.so`, writes a table to the workflow summary, and emits an annotation. **The inspected APKs do not contain the library in any ABI.** Both workflows completed successfully; the successful build does not imply SNI's native front is packaged.

- Debug workflow: [run 46474907640](https://github.com/Mamaliayda/eternal_vpn/actions/runs/46474907640)
  - `eternalvpn-1.2.45-universal-debug.apk` — **MISSING**, 116,025,742 bytes
  - `eternalvpn-1.2.45-armeabi-v7a-debug.apk` — **MISSING**, 84,374,361 bytes
  - `eternalvpn-1.2.45-arm64-v8a-debug.apk` — **MISSING**, 83,699,303 bytes
- Release workflow: [run 46474907711](https://github.com/Mamaliayda/eternal_vpn/actions/runs/46474907711)
  - `eternalvpn-1.2.45-universal-release.apk` — **MISSING**, 84,464,658 bytes
  - `eternalvpn-1.2.45-armeabi-v7a-release.apk` — **MISSING**, 55,650,265 bytes
  - `eternalvpn-1.2.45-arm64-v8a-release.apk` — **MISSING**, 55,057,931 bytes

The APK names and byte sizes are workflow annotations; `MISSING` is emitted by the new inventory step. No device test was performed.

### Provenance findings and stop decision

- In this checkout's available Git refs, `git log --all -- '*rstaspoof*'` finds no native binary history. `git ls-files` contains only the Kotlin RSTA manager/session/ECH sources, not a `.so`.
- `.gitignore` has no RSTA-specific ignore. `.gitattributes` applies Git LFS to all `*.so` files, but there is no RSTA LFS pointer or corresponding file in this checkout.
- `app/build.gradle` configures ABI filters for `arm64-v8a` and `armeabi-v7a` and `useLegacyPackaging = true`. It has no RSTA native build task/source; its comments describe native libraries generally as checked-in prebuilts.
- Both workflows use checkout with `lfs: true`. They explicitly build Xray and WSNet, but contain no RSTA download or build step. The APK results confirm that this setup currently supplies no RSTA executable.
- The upstream repository is `https://github.com/mlmvpn/mlmvpn_android`. Its source commit `c56b89f7007776e725c9a5d4c8b52fa033af150f` (“Source of 1.2.45”, 2026-11-01) explicitly says prebuilt `.so`, `.aar`, and `.dat` files are omitted from source snapshots and “The binaries ship inside each release's APK.” The current upstream `main` Git tree contains no `.so` path and only the Kotlin RSTA wrapper files. This indicates the intended distribution path is an upstream release APK, not an RSTA build step in this repository.
- The upstream Releases API lists v1.2.49 APK assets and their whole-APK SHA-256 digests: arm64 `fc4e76ee716b97e319858b84a6a38ea13dabb69ed27211d17b91ed46b8584071`; armeabi-v7a `3ec9dff879f2f8637b840f1e8fab9393d7c3cd591e251816d2dcd523e72fa3bf`; universal `4bbe3e796db92a44bd0831d5d34ad271a5b25b5a9529258602036df50ef138e1`. The API returned 404 for a v1.2.45 release tag. These are APK digests, **not** `librstaspoof.so` digests.
- The upstream repository root has a GPL-3.0 `LICENSE`, but the license/provenance of the particular prebuilt RSTA binary and any bundled third-party components was not independently established.
- Attempts to download the upstream release APK through `gh release download` were blocked because GitHub redirected to `release-assets.githubusercontent.com`, outside this sandbox's permitted outbound hosts. Therefore the APK could not be opened or its RSTA member extracted and hashed here.

**Safety decision:** no binary was restored, no hash was invented, and no replacement was written. Although upstream source documentation identifies release APKs as the intended distribution channel, this environment could not inspect the asset or verify the actual `.so` bytes and their specific license/provenance. Following the task's stop condition, further binary restoration and implementation steps 3–5 are blocked pending a verifiable binary source or a way to obtain the official release asset. Consequently, the requested binary SHA-256 is **not verified**.

### Changes and checks in this follow-up

- Workflow-only change: `.github/workflows/build.yml` and `.github/workflows/android-apk.yml` now report RSTA library presence per APK. Commits: `6b92fa5` (summary table) and `18e01b3` (CI-visible annotations).
- Both current workflow runs are green; their RSTA inventory annotations report **MISSING** for all six APKs above.
- `python3 tools/ui_audit.py`: exit 0; unresolved findings 0; 1,160/1,166 checklist items complete, with six device checks pending. No UI/theme files were changed.
- No signing secrets were read or modified. No startup logic, diagnostics UI, tests, or phone checklist changes were made because the task's binary-provenance stop condition was reached.
