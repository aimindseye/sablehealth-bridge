# M8-R8 — Native COLMI / recovery closure ledger

**Development candidate; no merge or reset approval.** Derived from the owner-approved `M8_GADGETBRIDGE_AND_RESET_ACCEPTANCE.md` and R7.4 evidence. Existing PRs remain draft. Health is unchanged; Bridge R8 increments version to 0.8.3-m8-r8 (22).

## Evidence and boundaries

R7.3 canonical run 9cbc973db985: app 815/925 (88.11%), core 336/345 (97.39%); both exceed the mandatory 80% and target 85%. All exact R7.3 PR workflows passed. R7.4 physical report showed completed read-only preview, sleep STRUCTURALLY_CONSISTENT, oxygen UNIFORM_FULL_DAY, audit UNVERIFIED_OR_INCOMPLETE, repeat marker absent, original Gadgetbridge enabled state restored. No native write was requested. These are historical results, not proof of R8 acceptance. No private values, raw records, backup material, device identifiers or credentials belong in this repo.

R8 makes audit outcomes explicit: permission missing/lost, oversized page, invalid/repeated token, page limit, timeout, security denial, read failure, incomplete native preview and preparation failure. A failed audit never displays partial comparison counts as a completed result. Existing bounded lookback, pagination, cancellation and import guards remain unchanged. The visible ring-history activity stays awake while foreground; it does not change global power settings, request grants or run on launch. Actual repeat reliability remains to be qualified.

## Required gates before implementation acceptance / RESET_READY

| Gate | R8 scope / outstanding proof | Disposition |
|---|---|---|
| Engineering | Exact R8 canonical build, Android/SonarCloud/Security CI, >=80% actual new-code coverage per changed module (target >=85%), registered signed APKs, no weakened checks | Pending R8 |
| A: Native acquisition | Read-only steps/pulse and protocol fields observed on R7.4; R8 diagnostics/repeat on actual firmware, date/clock/time windows, complete same-day Gadgetbridge baseline. For sleep, resolve date anchoring and verify stages/timing, then guarded import/readback if supported. For oxygen, resolve uniform full-day range meaning; no point synthesis. For HRV, establish date/cadence/units or record unsupported; never label proxy RMSSD. | Partial / HOLD |
| B: Automatic ring sync | Existing bounded scheduler/worker and journal need real opt-in, fresh scheduled attempt with app backgrounded, reconnect/retry, permission/Bluetooth failure and safe stop. Verify independent Health Connect readback, overlap and repeated import behavior. Separate consent and competing writer isolation required. Never enable automatic native sync during read-only isolation. | HOLD |
| C: Ring management | Battery/firmware and HR interval read observed; verify freshness/connection and qualified setting readback; unsupported writes remain disabled. | Partial / HOLD if required settings unavailable |
| D: Replacement | Same completed-day comparisons for required metrics, slot/time alignment, writer attribution, import/re-import safety and actual unattended operation with Gadgetbridge disabled (not uninstalled). A read-only record-shape match is not writer identity or post-import readback. | HOLD |
| E: Persistent inventory | Review essential/reconstructible/temporary/security-sensitive stores in both apps; confirm settings/reminders/source choices, write-safety journal, account binding and missing-record holds; no credentials/grants/registration transplantation. Identify unique data and recovery route. | Pending review and actual backup |
| F: Clean-install recovery | Both real encrypted app backups authenticated off-phone, app preview/selection, separate Health Connect/vendor/ring history recovery plan, exact signed APKs/receipts off phone. Disposable emulator wrong password/app, tamper, compatibility, interruption/cancellation, selective preservation, no activation, restart and re-import. Existing synthetic runner covers a subset; a synthetic re-export PASS alone is insufficient. | HOLD |
| Regression | Fresh stable cloud summary, steps, five activity and five recovery UI comparisons, source/units/visual consistency; independent provider/HC comparison when required. No fresh sync unless already-authorized summary-only mode and explicit owner flag. | HOLD from R7.4 |

Only owner can explicitly approve a limitation for a metric or configuration; if an essential function cannot be replicated, retain Gadgetbridge and HOLD replacement/reset. Do not infer permission to defer required functionality from structural preview success.

## Closure sequencing

1. Complete R8 engineering, CI and automated private device checks. Preserve R7 historical evidence by identity, not as a new candidate pass. Retain any HOLDs separately.
2. Complete remaining native import/parity/background/backup work together; no automatic approval from scripts. Record exact candidate hashes, independent evidence and accepted limitations. Owner reviews pre-reset data loss risks and decides whether to merge/reset. No tool erases Titan 2.
3. **M8-G post-reset** (only after explicit owner reset): install exact accepted signed apps; restore essentials, freshly authorize Google and Android permissions, register/pair ring, explicitly enable sync/reminders; verify actual records/source selection, UI/restart, duplicates/holds and independent ring operation. M8 CLOSED and M9 authorized only after this gate passes.
