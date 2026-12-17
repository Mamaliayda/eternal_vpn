# Eternal VPN — real-phone visual checks

**Status: not run.** These checks require a physical Android phone; source inspection and CI builds are not a substitute. Do not tick any item until observed on-device. Record the phone model, Android version, build/version, and date at the bottom.

## Setup

1. Install the same debug APK under test; grant VPN permission only when a check asks for it.
2. In **Settings → Display**, switch between the app's light and dark appearance. In Android/app language settings, choose Persian (فارسی) and enable RTL. Reopen the app after each change if needed.
3. Keep real endpoints private: redact addresses, account names, QR codes, and notification contents in any screenshots shared outside your device.

## Checks

| Done | Screen / action | Expected result | Required modes |
|---|---|---|---|
| [ ] | Home board and connection card | No clipped tiles or status labels; cards, navigation, system bars and connection states remain legible; scroll/drag interactions still target the intended tile. | Light + dark; Persian RTL; mixed text `سرور DE-Frankfurt 12` |
| [ ] | Settings → Display / wallpaper picker | Selected appearance and wallpaper are obvious; switching light/dark updates surfaces and system bars without low-contrast text or a stale preview. | Light + dark; Persian RTL |
| [ ] | Settings → VPN settings → app picker | Search, checkboxes, row labels and empty state remain aligned and usable; package names are not cut off unexpectedly. | Light + dark; Persian RTL; mixed Latin package name + Persian label |
| [ ] | Region/server picker and connection details | Country names, flags, IP/port and latency fit; technical values stay LTR and digits are readable inside Persian text. | Light + dark; Persian RTL; `فرانکفورت DE · 192.0.2.10:443 · ۱۲ ms` |
| [ ] | About screen | App title reads **Eternal VPN**; version, links and support rows are legible and do not expose legacy MLM branding. | Light + dark; Persian RTL |
| [ ] | Widget Studio, then add one widget to the launcher | Editor and preview match; widget title reads **Eternal VPN**; resize/configure and tap actions work. Launcher rendering is checked separately from the in-app preview. | Light + dark in editor; Persian RTL; widget host in both available system themes |
| [ ] | Notification shade and quick-settings tile | App notification title is **Eternal VPN**; channel/action text is clear; tile state and label remain understandable in the system-owned shade. | Light + dark system theme; Persian system language if available |
| [ ] | One form/dialog and one error/snackbar state | Text, actions and validation messages fit without overlap; dismiss/back behavior is predictable and no old branding appears. | Light + dark; Persian RTL; mixed `VPN / اتصال 12` |
| [ ] | Scroll a long help/tutorial page | Persian glyphs shape correctly; Latin acronyms, file names, addresses and digits retain their intended direction; no line is clipped. | Light + dark; Persian RTL; mixed Persian/English/digits |
| Scroll to the end of representative hosted screens | Last list item and action remain fully visible above the floating dock; repeat on a long settings list and a server/config list. | Light + dark; portrait; gesture and three-button navigation if available |
| Mozilla sign-in and browser-check shell | Verify Dusk title/back bar, loading indicator, offline/error message, retry action, and return/back behavior; Mozilla's webpage itself retains Mozilla styling. | Light + dark; online load plus airplane-mode/retry |

### Clean-IP scanner checks (Phase 1)

These checks are pending; they require real-device interaction and do not replace automated tests.

| Done | Screen / action | Expected result | Required modes |
|---|---|---|---|
| [ ] | Scanner first run with an existing legacy IP archive | Existing saved addresses remain available after migration; no malformed/private address is surfaced. | Wi-Fi; mobile data if available |
| [ ] | Repeat scan with a known prior winner | Prior winner is rechecked before fresh discovery; only current successful tests are presented as verified. | Same network, then a different network |
| [ ] | Cloudflare range refresh enabled, then disabled | Enabled state can refresh ranges and shows fallback/status clearly; disabled state does not request the remote ranges; scanning remains usable. | Online, then airplane mode/offline |
| [ ] | Forget current network evidence, then forget all | Per-network evidence is removed without clearing unrelated networks; forget-all clears saved evidence and UI confirmation is accurate. | Two distinct networks if available |
| [ ] | Scanner results and source attribution | TCP-open/scout/real-tested labels are distinct; latency is not presented as download speed. | Light + dark; Persian RTL |

### Clean-IP scanner checks (Phase 2 quality funnel)

| Done | Screen / action | Expected result | Required modes |
|---|---|---|---|
| [ ] | Ordinary scan with quality testing disabled | Discovery behaves as before; no repeat-test/download stage appears and the scan completes normally. | Wi-Fi and mobile data if available |
| [ ] | Opt in to quality testing and adjust top-N/top-K | Settings persist after leaving/reopening Scanner; values clamp to supported limits and top-K cannot exceed top-N. | Light + dark; Persian RTL |
| [ ] | Run quality stage with downloads disabled, then enabled | Stage progress updates; repeated real-delay metrics and subnet-diverse winners are shown; download traffic is absent when disabled and respects the displayed per-run cap when enabled. | Wi-Fi; metered mobile data only with consent |
| [ ] | Enable delayed stability retest | Chosen delay is observed, progress communicates the wait/retest, and each winner shows stable, variable, or failed retest accurately. | Stable network; allow up to 3 minutes |
| [ ] | Stop during repeat tests or stability wait | Stop returns promptly, the progress indicator is no longer active, no untested IP is marked as a quality winner, and already completed visible measurements remain intact. | Wi-Fi |
| [ ] | Retest one IP from its result row | The targeted address alone is rediscovered and quality-tested; its quality measurements and archive entry update without invoking archive-cleanup behavior. | Wi-Fi; light + dark |

## Device record

- Phone/model: ______________________________
- Android version: ___________________________
- Build/version: ______________________________
- Date: ______________________________________
- Notes / failed checks: _______________________

## Outstanding checklist rows (`SCREENS_CHECKLIST.md`)

These six rows still require a real phone; none is marked complete here.

| Checklist row | Short phone step |
|---|---|
| Shared RTL behavior of cards, pills, icons and navigation | Set app language to Persian, open Home and Settings, and verify card/pill alignment, icon direction and navigation placement. |
| Loading/empty/offline/connected/connecting/failure/retry/permission states across destinations | Walk the listed states on a real connection and VPN permission prompt; inspect representative destinations and retry/recovery. |
| Light Soft Dusk palette | Select Light in app appearance; inspect text, controls, cards, dialogs and system bars for clipping and contrast. |
| Dark Soft Dusk palette | Select Dark in app appearance; inspect the same surfaces and transitions for contrast and legibility. |
| Persian RTL layout and mixed-script values | Use Persian with RTL; inspect alignment and icon direction plus Latin hostnames, IPs, ports and digits staying readable/LTR. |
| Release build visual smoke test | Install the CI test-signed release APK (not a production-signed release), launch it, inspect About/Home and perform one connect/disconnect flow. |
