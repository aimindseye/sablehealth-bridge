# R12 consolidated UI and device acceptance

Candidate, not an accepted release. Existing R11.4 issue #10 remains open until its independent safety and unattended observations are accepted. No new runtime permissions, OAuth scope, import algorithm, auto-consent, account binding, journal, or reader changes. No raw health values are persisted by the new UI. No API score discovery or source sharing in R12.

- Dashboard, Sleep, History, Sources and Settings are directly reachable, including while automatic sync is busy.
- Preview reads through the existing manual controller; it never invokes an apply callback. When a manual token is absent, explicitly connect Google Health; do not reuse automatic credentials or silently grant access.
- Separate explicit apply remains controlled by the original Decision.canWrite and fresh reconciliation. Source status, normalized/source totals, and overlay warnings remain accessible.
- Source preview is memory-only and may be absent until the user opens and reads it. It is labeled selected preview, not last imported sleep.
- Session ratio is an estimate from complete classified contiguous stages and the session denominator, not provider efficiency or Sleep Score. Missing/unknown/invalid stages withhold the estimate.
- Presentation-only preferences: System/Light/Dark, Auto/Q25/Titan 2/P26, setup seen. Existing automatic configuration bypasses first-run setup. A wizard can be reopened; it never enables automatic imports or grants permissions implicitly.
- Q25: fixed five-tab navigation, 48dp actions, two-column stage totals. Secondary details and settings are scrollable. No claim of physical Titan 2/P26 compatibility from a Q25 fixture.
- Native checks: light/dark dashboard, loaded sleep, source details, history, sources, settings, setup; preview access during on/off/busy; explicit read versus write, no real account.
- Quality: existing whole-module >=80% coverage, added real changed-line/condition >=80% per module, Sonar quality gate, security, lint, Detekt and ktlint; no gate exceptions. Test-only instrumentation dependencies, no production dependency or permission changes. Full native and owner device qualification remain mandatory.
- Physical: in-place upgrade, preserved automatic consent/preferences, preview on/off without writing, all sleep fields, conflict/no-change, automatic sync and manual review boundaries, sources/diagnostics, history, wizard, themes, keyboard. Stop/restart and revocation are deliberate owner tests, not automatic runner mutations. Keep personal evidence private. Owner alone merges/signs releases.
