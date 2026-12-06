# M8-R9.9 — prospective native ring writer cutover

Development candidate against Bridge `2a8cc44c419ab40274e346bfd93f184e3cb7b115` and Health
`989d59959e06c71bf67da803746db62b75126af5`. Health production is unchanged. This revision is not a
Gadgetbridge retirement approval or RESET_READY. Keep all historical records and keep Gadgetbridge available.

R9.7 passed four Android instrumentation tests with synthetic Health Connect data. R9.8.1 completed seven
real selected-day read-only audits, finding no empty candidate. These receipts do not prove exclusive writer
identity or independent sleep anchoring. M3/M5–M7 aggregate and display existing sources; this change is only
in Bridge's prospective automatic native steps/pulse writer.

## Policy

* Fresh explicit consent, after the owner has compared ring clock/day and paused other ring writers, begins
  at the NEXT local or selected UTC civil midnight. Only subsequent completed, eligible 24-hour days can be
  written; a partially elapsed current day and all historical days are excluded. Stopping removes the new
  consent boundary; reenabling creates a fresh boundary. Existing old consent stays on the original strict
  policy, never automatically widens. Stop old sync before upgrading. Manual imports keep the old strict guard.
* Default deny foreign overlaps. Optional independent-source declarations require owner verification of the
  actual exclusive steps/pulse routes, no ring relay/round trip, and exact matching application, reported
  manufacturer/model, device kind and automatically-recorded method. Only Samsung Health with supported
  Galaxy Watch metadata and Google Health with explicit Fitbit Air band metadata are candidates. Google Health
  is often a mixed source; leave its declaration off unless independently established. Metadata is not hardware
  proof. Unknown/incomplete/other-device/manual/foreign ring records hold, including Gadgetbridge. No package
  name alone is sufficient. The allowlist is deliberately narrow; new observed labels need independent review.
* Two complete broad, bounded checks before the write (worker precheck and import mutex), and a fresh broad
  independent readback after per-ID verification. Check permissions before and after, retain pagination and
  30-second timeout. Own records must be absent before, and exactly match all expected client IDs, values,
  offsets and metadata afterward. Other declared independent records are permitted only if nonidentical shapes.
  A foreign identical step record or complete pulse record is held. This is not proof of cross-store identity
  or detection of every fragmented relay. A concurrent/late foreign writer can still create ambiguity. No
  automatic retry after an uncertain write; existing durable day reservations and backup merge remain unchanged.
* No new Android permissions, dependencies, endpoints, firmware commands, writes to other origins or deletion.
  Cutover consent is never restored; fresh opt-in is required after reinstall. Existing journal remains essential.
* Sleep date anchoring and stage parity remain unresolved; oxygen hourly ranges are not point observations;
  HRV proxy is not RMSSD; configuration writes remain unsupported. No invented raw records. Compare actual
  independent Gadgetbridge evidence before changing those paths. R9.9 does not waive essential parity.

## Acceptance still required

Exact Android/Sonar/Security, real per-module >=80% differential coverage, signed candidate, physical prospective
worker and readback alongside legitimate independent sources, verified no unwanted ring round trip, dated
independent sleep/stage and oxygen/HRV/configuration parity or explicit owner-accepted limitations, off-phone
backups and actual clean-install restore, separate Health Connect/Gadgetbridge/vendor recovery. M8-G after an
owner-controlled reset is mandatory before M9. This package never executes a reset or restore on a real device.
