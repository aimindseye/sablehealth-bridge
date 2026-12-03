# M4 quality completion candidate

Status: HOLD pending local, CI and independent qualification. No release or merge approval.

Evidence parent: `8c5ec17e1b517bcd92a257d76a977dc6f19c90e6`, tree `526119132375f388fd8982afebfb9a613fbae03b`.
The fixture repair evidence archive contains 79 verified SHA256 entries. All Android and core unit-test tasks passed. Original overall coverage gate passed (core 94.47%, app 84.72%, combined 86.33%). Exact changed-code gate failed on app 1381/1782 (77.50%); core 413/432 (95.60%). Four Detekt MaxLineLength findings remain. These are historical results for the evidence parent only.

Changes: split the four reported lines; exercise real activity lifecycle, actual worker off/stale generation, fixed provider query argument validation and unauthorized read rejection, energy and oxygen consent UI, status/history, and bounded REST rollup/paging behavior. Provider authentication still precedes validation; no caller bypass, scope or permission changes. No real accounts, health data, keys, network or device access in synthetic tests. Tests not yet executed on the Android toolchain by the author. Real signature/caller IPC and physical-device behavior remain device acceptance requirements.

The original formatter, tests, static analyzers, overall and differential coverage gates remain mandatory. A fresh exact commit must satisfy both gates before push to draft PR #24. Preserve failed evidence, no reset or force-push; owner alone merges. Further changes may be required if coverage remains below 80%, scanner findings drift, or platform tests fail.
