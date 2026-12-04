# M6 read-only activity summaries

M5.3 /v1/steps is unchanged. /v2/activity adds five bounded daily projections using the same signature permission, account binding and consent generation. No additional scopes or Health Connect writes. The three daily rollups are default-provider reconciled distance (millimeters to km), active energy (kcal), and total calories (kcal). Exercise reconciliation is fully paged within four pages of 25, grouped by civil start day; completed nonoverlapping sessions only. Recorded exercise duration is elapsed session time, including pauses, not Google active minutes or active-zone minutes. A completed empty exercise response counts zero recorded sessions; an incomplete/invalid query exposes no series. Missing rollups are not zero. Optional errors remove only the corresponding series; auth errors pause the existing cloud path. Vitals/native ring expansion is not included.

Live API capability evidence: December 3 CLI returned 7 daily rollups each for distance, active energy and total calories, and 5 reconciled exercise records. This is not an independent value-comparison or live M6 deployment result.

References: https://developers.google.com/health/reference/rest/v4/users.dataTypes.dataPoints/dailyRollUp
https://developers.google.com/health/reference/rest/v4/DistanceRollupValue
https://developers.google.com/health/reference/rest/v4/ActiveEnergyBurnedRollupValue
https://developers.google.com/health/reference/rest/v4/TotalCaloriesRollupValue
https://developers.google.com/health/reference/rest/v4/users.dataTypes.dataPoints/reconcile
