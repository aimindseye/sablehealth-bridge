# Sable Health Bridge

**Current baseline (2026-12-05):** 0.7.0-m7 (vc18), M7 closed, PR #27 merged. Titan 2 is the primary physical device; personal-use qualification only, not public distribution approval.

**Development tracking:** [Approved M8–M14 roadmap](https://github.com/aimindseye/sablehealth/blob/main/docs/sable-health/DELIVERY_ROADMAP_AND_ACCEPTANCE.md) · [M8 Gadgetbridge replacement and reset acceptance checklist](docs/M8_GADGETBRIDGE_AND_RESET_ACCEPTANCE.md). M8 is approved for development, not implemented. Essential local data backup/restore in both apps and post-reset recovery are required before M9; wearable registration and authorization are repeated after reset.

The remaining README sections retain earlier implementation/build context for traceability, not current capability or release status; the active roadmap and exact candidate evidence take precedence.

**Implementation accepted for owner integration; unattended-device acceptance pending. Not qualified for public distribution.** Native Android sleep-only Bridge for Google Health / Fitbit Air to Health Connect. Sable Health remains a read-only consumer. See [R11.4 implementation acceptance](docs/R114_IMPLEMENTATION_ACCEPTANCE_2026-11-26.md) and [open device follow-up #10](https://github.com/aimindseye/sablehealth-bridge/issues/10).

## Behavior

Google Identity Services requests the single Google Health sleep read-only scope. Access tokens remain in memory; Google Play services manages its own authorization state. No desktop client JSON, client secret, server auth code or refresh token is used by this app. Clear session forgets the manual in-memory token, not Google's grant or automatic-sync consent. Use the same Google account as Fitbit Air and the configured Cloud project.

Manual preview reads the Google-wearables source family over a recent 14-calendar-day window, with per-session navigation and stage/overlay compatibility. Source validation, exact reconciliation, and fresh source and Health Connect review precede a manual write. Uncertain or overlapping records may be held. Identical existing records are skipped; explicitly reviewed Bridge-owned updates or duplicate removal remain subject to the manual policy. No foreign records are altered or deleted. Health Connect stage data is not invented.

## Automatic sleep synchronization

Default OFF. Explicit enable requires sleep read/write and background read access, Google authorization and a salted account binding. The Dashboard offers Sync now and an always-accessible Preview sleep entry. Settings offers 15/30/60-minute intervals (default 30; choose before enabling), explicit enable/stop and appearance/device choices. History shows aggregate recent runs. Sleep and Sources expose manual review and sanitized diagnostics independently of automatic sync. WorkManager uses unique network-constrained periodic and immediate jobs; foreground opening can trigger a sync. First completed run reconciles 14 calendar days; recurring runs reconcile seven days. Timing is best effort and may be delayed by Android. Force-stop prevents normal unattended operation until reopened.

Automatic writes are insert-only for eligible completed source records, using fresh Health Connect reconciliation inside a shared manual/automatic write lock. Exact matches are skipped and journaled. A private durable journal reserves an opaque identity before submission, records confirmation after readback, and holds unresolved attempts, missing previously observed records, conflicts and updates rather than blindly retrying or recreating them. No automatic updates or deletions. Another app may write concurrently; there is no cross-app atomic transaction. Stop or permission loss blocks subsequent writes once observed; a write already submitted can finish. Account changes or authorization requiring interaction pause automatic sync. No interactive authorization is launched from the worker.

Local private storage contains salted account binding, consent generation, opaque import identities and bounded aggregate run status, not OAuth tokens, raw sleep payloads or account names. No additional backend, telemetry, Bluetooth or health scopes. The independent 2-minute/75-minute read-only background probe remains available and never writes. See [R11.4 design and qualification history](docs/R114_AUTOMATIC_SLEEP_SYNC_2026-11-26.md).

## Qualification and release status

Exact tested implementation: `76d5d7dee09f6f7f75d29b238154546c0a2ddd33` (PR #9). All six production CI checks, local quality and dependency/security qualification, and signed release verification passed. Actual incremental core/app coverage 100%/84.72%, cumulative 99.58%/85.76%, meeting the >=80% per-module requirement. Owner reported 9 of 15 device checks passed; new unattended import, Sable Health display of that import, reboot/network recovery, stop, permission revocation and preservation of existing records remain pending in issue #10. No full background-write acceptance or public release is claimed. Do not uninstall or clear app data for routine updates. Stop sync and investigate any safety failure.

## R11 toolchain and security qualification

AGP 9.2.1, Gradle 9.4.1 (distribution SHA-256 pinned), Kotlin JVM/Compose plugins 2.4.21, compile SDK 37.0, target SDK 36, min SDK 30, JDK 21. Android uses AGP built-in Kotlin. The existing audited Gradle 8.13 wrapper launcher/JAR is retained as bootstrap for the pinned distribution. WorkManager 2.11.2 and Health Connect 1.2.0-alpha06 are unchanged. The latter remains a prerelease with owner-accepted personal testing risk, not distribution approval. The exact dependency inventory and fresh OSV evidence passed; existing release-license gaps and source-attribution policy review remain open. All existing quality and security gates remain mandatory for subsequent code changes. See [R11 historical qualification](docs/security/R11_FINAL_QUALIFICATION_2026-11-26.md) and [third-party notices](docs/third-party/README.md).

## Research and acknowledgements

Thanks to the [Google Health API](https://developers.google.com/health/) and [Android Health Connect](https://developer.android.com/health-and-fitness/health-connect) documentation, [Sable Health](https://github.com/aimindseye/sablehealth), [FitMesh Sync](https://www.fitmesh.fit/en/integrations), [Open Health Sync](https://github.com/soma-intelligence/open-health-sync), [Open Wearables](https://github.com/the-momentum/open-wearables), [fitbit-air-mac (Raphael Hauser)](https://github.com/raphaelhauser/fitbit-air-mac), [fitbit-air (Thore Koritzius)](https://github.com/ThoreKoritzius/fitbit-air) and [Golden Gate](https://github.com/Google-Health-API/golden-gate) for platform documentation and relevant research/comparisons. These links acknowledge research, not code inclusion, affiliation, endorsement or supported direct BLE integration. See [Bridge research and evidence](docs/research/BRIDGE_RESEARCH_2026-11-26.md) and [Sable Health research archive](https://github.com/aimindseye/sablehealth/tree/main/docs/sable-health). Third-party dependency notices remain separate in [docs/third-party](docs/third-party/README.md).

## Android testing and release qualification methodology

See [Android testing methodology](docs/ANDROID_TESTING_METHODOLOGY.md) for the Q25-first emulator, instrumentation, visual regression and signed-device qualification requirements. This policy defines the migration; existing executable gates remain mandatory and the new runner is not yet implemented.

R13: read-only Preview may silently use existing account-bound automatic consent; explicit manual Connect and fresh review are required for writes. History distinguishes scheduled, foreground, manual and enable runs, with aggregate hold reasons; old rows have unknown origin. Candidate analytics diagnostics report fixed field presence/types, never values. See `docs/R13_CONSOLIDATED_ACCEPTANCE.md`.
