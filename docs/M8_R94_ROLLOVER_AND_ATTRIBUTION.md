# M8-R9.4 — overnight preview and device attribution

Partial implementation candidate on accepted R9.3.3 Bridge head `53e723f7f6d9649e8b7525b8388001edb72bce7d`. Health is unchanged. Selected Dec 5, 2026 raw offsets 1350/435 and 525 total stage minutes support a candidate interval Dec 4 22:30–Dec 5 07:15 under the end-date assumption. Individual stage durations in tests are synthetic. Neither date anchoring nor physiology has been independently qualified. Preserve raw offsets in UI. Invalid duration, duplicate days, unknown stages, all-awake timeline and ambiguous clocks remain rejected as applicable. Positive rollover is normalized only for the preview/structure path; no native sleep writes are added.

Report counts of COLMI R02 ring metadata, other reported make/model, and incomplete or contradictory device attribution separately from data-origin counts. No package IDs, device identifiers or raw records added to diagnostics. Metadata is advisory, not verified wearable identity. Existing broad overlap, consent, reservation, exact independent readback, permissions and background policy unchanged. No deletion, overwrite, setting changes or new permissions/dependencies.

## Closure ledger

| Gate | State on delivery | Evidence required |
| --- | --- | --- |
| Overnight civil preview | implementation candidate | exact CI, canonical coverage, fresh same-day and rollover stage boundaries |
| Date anchoring | HOLD | independent source interval comparison, same and cross-midnight dates |
| Source coexistence | HOLD | independent attributable ownership and aggregate comparison; metadata alone insufficient |
| Native write/readback | HOLD | explicitly consented isolated day, broad no-overlap, reservation and independent exact readback |
| Native background | HOLD | real unattended schedule, reconnect, cancellation and readback |
| Oxygen/HRV | HOLD | independently validated semantics, dates and units; no synthetic samples |
| Backup/restore | HOLD | isolated restore and reservation continuity, not production reset |
| RESET_READY / M8 closure | HOLD | all gates independently evidenced, separate explicit owner authorization |

Keep Gadgetbridge, both PRs in draft, native automatic sync unchanged, no data removal or factory reset. No standalone production release or signing in this package.
