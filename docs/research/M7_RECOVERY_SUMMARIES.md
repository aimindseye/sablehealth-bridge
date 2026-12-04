# M7: reconciled daily recovery, existing sleep boundary

Add five versioned daily read-only recovery streams: provider daily RHR (bpm), daily average RMSSD (ms), daily mean SpO2 (%), main-sleep daily mean respiratory rate (breaths/min), and nightly skin temperature minus the provider's baseline (Celsius delta; both required). All-sources reconciliation is performed by Google, not by averaging device readings. The reconcile response has no trustworthy per-device attribution, so the IPC reports provider policy, never a guessed wearable. No raw samples, remote record identifiers or account identities are exported.

The existing /v1/steps and /v2/activity routes are unchanged. /v3/recovery is signed, bounded to 7 days and 35 scalar rows, guarded by current summary-only consent and the existing account binding and run status. Every stream is accepted only after complete bounded pagination, with unique dates and exact units. Optional failures, including endpoint-specific HTTP 403, omit only that stream; HTTP 401 pauses the run and the existing account check is still required before publication. No new authorization scopes, HC writes, worker, dependencies or build rules. Existing separately consented Fitbit wearable sleep reconciliation and native ring imports are unchanged. Cross-device cloud sleep replacement and additional ring decoding are explicitly not qualified in M7.

Prior CLI evidence showed 7 RHR rows, 11 daily HRV list rows, 16 daily SpO2 list rows and 7 reconciled SpO2 rows, 7 respiratory rows and 7 sleep-temperature rows. List results are not proof of deduplication; reconcile availability for the other four streams requires live acceptance. Missing optional values remain missing.

Official contracts:
https://developers.google.com/health/reference/rest/v4/users.dataTypes.dataPoints
https://developers.google.com/health/reference/rest/v4/users.dataTypes.dataPoints/reconcile
https://developers.google.com/health/data-types/sleep
