# Clean-IP scanner device checks

**Status: not run.** These checks require physical Android devices; CI is not a substitute.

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
