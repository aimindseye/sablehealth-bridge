# M4 PR #24 — initial CI correction

**Decision: HOLD until fresh full CI and independent device qualification.** Original candidate `77e8cec7e7f1e71ab7885881d58e1e4121abff2e`; main baseline `2d379f30ae75710a86fb163c42ee28b0632dab64`. Parent requirements: [SH-ADR-004](CLOUD_HEALTH_QUALIFICATION_AND_M4.md) and [M4 implementation](M4_IMPLEMENTATION_2026-12-02.md).

## Verified failures

- Android SB-R1 run 47034573511: `tools/check-contract.py` rejected the four M4 Health Connect permissions before compilation. Subsequent missing artifact upload was consequential.
- SonarCloud run 47034573307, Security run 47034573244 (CodeQL and MobSF): Kotlin 2.4.21 `TYPE_INTERSECTION_AS_REIFIED_ERROR` at M4SummaryProvider.kt:43. Gitleaks passed.
- Additional deterministic blocker identified by source review, not a completed scanner finding: the MobSF frozen manifest hash refers to the pre-M4 manifest. This correction pins the exact reviewed M4 manifest; all six historical finding fingerprints, scanner identity, release SDK checks, other frozen hashes, and fail-closed gate remain unchanged. Fresh actual SARIF must match exactly; no new finding is accepted.

## Corrective scope

Explicit `arrayOf<Any?>` for the heterogeneous cursor row. Preserve order, nullability, field values, caller checks and read-only provider. Retain existing exact permission allowlist, add only the four approved M4 entries, validate exact signature permission, non-exported activity, no alias/filter, exact provider declaration and no URI grants or path overrides. Keep the previous sleep/ring checks intact. No changes to manifest, dependency versions, CI workflows, SDK levels, coverage thresholds, import code, consent defaults, or prior PR merge state. Manifest pin update is source review only, not scan or release approval.

## Evidence and limitations

Local synthetic manifest mutation tests and exact candidate blob guards are supplied; Android compilation, formatting, lint, Detekt, full test execution, per-module changed-code coverage >=80%, fresh MobSF and CodeQL, and real signed caller/device checks remain pending. The fixture is the verified candidate manifest, not private evidence. Coverage has not yet been measured. Further failures beyond the blocked stages may emerge. No signing, install, or merge authorization.
