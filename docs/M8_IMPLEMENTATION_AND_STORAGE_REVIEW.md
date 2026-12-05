# M8 implementation candidate — storage review and acceptance boundary

Reviewed against Health main `72794fd4ebed21fd13d4509319c630f43d7efd56` and Bridge main `d437232b23d00dcd86ab66edc16709eff727c2d7`. Both documentation/CI PRs merged with green PR CI. See `docs/M8_GADGETBRIDGE_AND_RESET_ACCEPTANCE.md` for the controlling milestone; this candidate does not close it.

## Scope and explicit hold

Existing M34B foreground native history supports validated steps/pulse, battery/firmware and read-only sleep/oxygen previews. This candidate adds an explicit automatic completed-day steps/pulse path, hourly WorkManager rotation over the seven-day window, reconnect via fresh bounded transactions, shared read exclusion, generation and permission checks, overlap holds and durable pre-submission day reservations. Existing manual import uses the same reservation policy. No network for the ring, new Android permissions, OAuth scopes, device settings commands, new dependencies, source-identity inference or Health Connect deletes. The user must verify clock/day and pause other ring writers before enabling. Scheduling is best effort; no guaranteed realtime data. An already submitted insert can complete after stop; uncertain attempts remain held. Other apps cannot be atomically locked out. Existing overlap from ANY writer holds the entire day, so independent ring operation in a multi-wearable scenario is not established. A clock change cannot silently reinterpret a previously attempted day. A changed local zone holds until deliberate re-enable. Ring has bounded history; outages can lose data. No retry of an uncertain write.

Sleep relative-day/stage mapping remains unqualified on the actual firmware; oxygen packets contain hourly min/max ranges, not instantaneous observations; native HRV decoding and supported ring configuration commands are not implemented. No new invented Health Connect data. These are **open M8-A/C/D requirements**, not waived. The candidate cannot justify Gadgetbridge retirement or Titan 2 reset. Do not remove Gadgetbridge. A future revision of this same consolidated milestone must close required parity gaps and real background/reconnect qualification.

## Source-reviewed persistent storage inventory

| App / store | Classification | Recovery action |
|---|---|---|
| Health `sable_health_m0` dashboard, appearance, chart/view/period, goals, profile, data mode/refresh, m3 scope/mappings/preferences | Essential configuration | Existing allowlisted v1 backup. Test fresh preference restore. |
| Health `onboarded`, `fitbit.sync.user_confirmed` | Local consent/confirmation | Reconfirm; deliberately excluded. |
| Health `w1_reminders` interval/start/end | Essential configuration | Existing backup; no activation or due timestamp restored. |
| Health live readings / reconciled cloud displays | Reconstructible | Read from Health Connect and protected Bridge summary interfaces after fresh permissions. No app-owned historical database identified in reviewed source. |
| Bridge `sbr_ui` appearance/profile | Essential configuration | Existing backup. Setup acknowledgement repeated. |
| Bridge `sbr_auto_sync` interval / bounded aggregate history | Essential configuration / diagnostic history | Existing backup. |
| Bridge `sbr_auto_sync` `seen_sb-r1-<hash>` reservations | Safety history | Authenticated backup extension; merge, never delete; unresolved takes precedence. Sleep source key uses provider identity hash, not raw provider ID. Fresh Google authorization is still required. Missing prior records remain held by existing policy; exact existing observations can be independently verified. |
| Bridge `sbr_auto_sync` salt/binding/generation, current status, initial-complete | Security-sensitive / reconstructible | Reauthorize; never transfer. |
| Bridge `sbr_m4_sync` summary cache, status/history, fixed summary mode | Reconstructible / diagnostics | Fresh summary sync; historical diagnostic status is not required for operation, never marked fresh after restore. |
| Bridge `sbr_m4_sync` salt/binding/generation | Security-sensitive | Reauthorize. |
| Bridge `sbr_m4_journal` account-bound key/fingerprint/state | Safety history | Archive encrypted opaque rows into `sbr_m8_recovery` on restore; never transplant to active account-bound journal. Measurement enable held if restored archive is nonempty. Existing summary-only route remains unchanged. Future account-specific journal reconciliation is required before enabling measurement writes. |
| Bridge `sbr_ring_registry` address/opaque registration | Security-sensitive | Re-register locally. Excluded. |
| Bridge `sbr_m8_ring` generation/registration/zone/cursor/status | Reconstructible local consent | Fresh registration, clock review and opt-in; no automatic activation on restore. Hourly schedule fixed. |
| Bridge `sbr_m8_ring_journal` day reservations | Safety history | Preserve/merge in encrypted backup. Hold overlapping day attempts, including after clock changes. No raw health values. |
| Bridge `sbr_m8_recovery` archived cloud rows | Safety history | Include in subsequent backup; hold old measurement writes. |
| Bridge `sbr2a_probe` / WorkManager DB | Temporary scheduling/diagnostics | Recreate work after fresh consent; no DB copy. |
| Health Connect / vendor history / Gadgetbridge | External ownership | Separate verified recovery plan. Sable backup does NOT export this history. |

Source review searched both repositories for SharedPreferences, filesDir, openFileOutput, Room database builder, getDatabasePath and cacheDir. This is not an exhaustive runtime filesystem inspection; clean-install/actual device verification remains required. No unique raw measurement store was identified in reviewed source. The backup extension retains existing AES-GCM format, KDF, 128 KiB file cap and v1 compatibility. A bounded 96,000-character canonical recovery representation is chunked to fit existing field limits. Large or invalid archives fail closed, never truncate; if actual state exceeds limits, RESET_READY is blocked until a safe extension. Each preference file is committed separately; after interruption, repeat the merge with the same authenticated file. No global transaction is claimed. Stop **all** sync before Bridge export/restore; restore Write-safety history first, then settings. Old v1 files restore settings only and are not reset-ready evidence. No passwords/backup files/logs shared. Both export paths authenticate/decode reopened data in addition to byte comparison.

## Required acceptance (not performed by author here)

- [ ] Exact paired CI and canonical builds, >=80% measured changed-code coverage for each changed module, no security/quality weakening. No executable core change in Health; its core differential gate must report no executable changes, not invented coverage.
- [ ] Paired signed exact APK upgrades, previous cloud/sleep/activity/units UI regressions, both themes and keyboard/trackpad.
- [ ] Private Gadgetbridge comparison of completed-day steps and pulse, clock/time and complete preview. Verify background read permission and opt-in only after confirming source. Hold on any overlap, denied grant, missing/partial result, zone change or uncertain submission; no deletion to force acceptance. Verify repeat and interrupted attempt never replay. Verify normal scheduled run with app closed (not force-stopped), reconnect and stopped state.
- [ ] Close missing native sleep, oxygen, HRV and supported configuration scope per approved M8 criteria; qualify parity before disabling Gadgetbridge for normal use. If a metric is unsupported, document evidence and obtain owner agreement on acceptable limitations. Native oxygen ranges are not synthetic HC point records.
- [ ] Test both encrypted backups on disposable clean emulator/profile with synthetic settings/journals and old v1 files. Wrong passphrase, tampered file, wrong app, cancel, stopped guards, restore history before settings, conservative merge/restart, no permission/activation transplant. Secure screens stay protected. Do not clear or uninstall the physical apps for a rehearsal.
- [ ] Actual owner backup authentication and off-phone copy, separate Health Connect/vendor/Gadgetbridge recovery coverage, exact signed APK retention. If any unique data cannot be recovered, HOLD reset readiness. Do not upload private backups.
- [ ] Owner-approved reset only after full M8 acceptance; repeat registration and authorization, restore settings and safety history, deliberate sync enable, verify recoverable history and deduplication. M9 remains blocked until post-reset acceptance.

No implementation or physical PASS is inferred from standalone JVM or Python fixture tests. This is a partial M8 implementation candidate, not full replacement or RESET_READY.
