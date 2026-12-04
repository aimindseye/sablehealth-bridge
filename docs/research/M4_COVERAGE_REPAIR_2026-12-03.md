# M4 quality and coverage repair — 2026-12-03

Status: candidate; no release approval. Exact local parent `52bda2d484fe1daa864aeaf01aa53d8ec4f37b49` / tree `827aa52b20892ec716a83d5fe4b5ba1b1f208c42`. Remote PR #24 remains at `bb6a3f705de470116f0652d91ca62ceb49287725`; main base `2d379f30ae75710a86fb163c42ee28b0632dab64`. Previous owner evidence: `m4-coverage-evidence.zip`, SHA256 e19df1aae3b8c571f0806073500776cc148f303a7eac119992d736ad635a86ff.

## Measured evidence (previous candidate)
- 42 archive file hashes verified. Independently mapped the unified Git diff to JaCoCo executable lines and branch outcomes. Core 410/429 (95.57%); Android app 559/1601 (34.92%). Overall module results: core 1364/1444 (94.46%), app 5381/7141 (75.35%). Combined overall 78.57% is informational; each module must meet 80%.
- 26 app and 7 core weighted Detekt issues: 32 overlength lines, one preview complexity issue. Compile, unit tests, APK assembly, Android Lint, ktlint, source contract and 45 Python tests passed on previous candidate. Coverage and Detekt blocked publication.

## Candidate changes
- Address the reported source line lengths without changing analyzer configuration. Extract preview outcome/read operations and the foreground consent controller; the real Android authorization/permission launchers remain in the non-exported activity. Reject stale authorization/permission generations. Keep tokens in memory.
- Extract typed Health Connect gateway, run-session and worker orchestration ports; production adapter uses the same Health Connect client, WorkManager and account-binding safeguards. No new dependencies or permissions. Journal insert-only semantics retained.
- Keep the provider signature/package/permission checks; isolate cursor construction for deterministic tests. No cross-app access relaxation. Physical signed-caller acceptance still required.
- Add synthetic behavioral tests across foreground/Compose UI, REST transport, bounded responses, native record conversion/read paging and permission checks, run session, worker states, reservation journal, cache corruption, stale state and read-only provider decisions. No personal records or tokens in fixtures.

## Verification and disposition
- Actual core Kotlin fixture harness passed 13/13; static line-length audit on candidate changed Kotlin sources passed before formatter. New Android tests, production Gradle/Detekt/ktlint, actual differential and overall coverage, signed caller, fresh MobSF/CodeQL/Sonar, and device acceptance are NOT author-qualified here.
- The Mac runner checks exact local parent/tree, original file SHA256s, origin/main/remote PR head, clean checkout, approved paths and no gate/config change. Formats only within scope, commits locally, invokes original complete build/quality commands and both unmodified coverage gates. If a build fails, fresh reports are collected and both coverage gates run when present. It pushes only if every required check passes and the remote identities remain unchanged. No main merge, signing, install, reset or force-push.
- Remaining release checks: full M4-01 through M4-08 acceptance, private live energy conversion/explicit consent, source attribution, signed provider access and negative caller, physical Titan 2, independent Ubuntu, all remote checks. Actual outcome is recorded from execution, not projected from test count. No clinical claims.
