package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.Action
import io.github.aimindseye.sablehealthbridge.core.AutomaticSleepAction
import io.github.aimindseye.sablehealthbridge.core.Decision
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class R13DiagnosticsTest {
    @Test
    fun capabilityDiscoveryReportsOnlyFixedNamesAndTypes() {
        val sleep =
            JSONObject()
                .put("efficiency", 97.3)
                .put("sleepScore", "private-score")
                .put("private-key", "private-value")
                .put("summary", JSONObject().put("sleepScore", 84).put("restlessness", JSONObject.NULL))
        sleep.put("interruptions", JSONObject().put("secret", "private"))
        val report = schemaReport(listOf(JSONObject().put("sleep", sleep)))
        check(report.contains("efficiency=NUMBER"))
        check(report.contains("sleepScore=NUMBER/STRING"))
        check(report.contains("restlessness=NULL"))
        check(report.contains("interruptions=OTHER"))
        check(report.contains("sleepingHeartRate=NOT_OBSERVED"))
        check(report.contains("Other sleep/summary fields present: YES"))
        check(listOf("97.3", "84", "private", "secret").none { report.contains(it) })
        check(schemaReport(emptyList()).contains("Other sleep/summary fields present: NO"))
    }

    @Test
    fun historyMigratesLegacyAndRetainsOnlyValidatedAggregateReasons() {
        val legacy = parseSyncHistory("COMPLETE|100|1|2|3").single()
        check(legacy.trigger == SyncTrigger.UNKNOWN && legacy.holds == null)
        check(heldExplanation(legacy).contains("not recorded"))
        val holds =
            AutomaticSleepAction.entries
                .filter { it.name.startsWith("HOLD_") }
                .fold(SyncHoldReasons(deferred = 2)) { acc, action -> acc.record(action) }
        val report = SyncReport(SyncStatus.COMPLETE, 0, 2, 7, 200, SyncTrigger.SCHEDULED, holds)
        val raw = appendSyncHistory(listOf(legacy), report)
        check(parseSyncHistory(raw) == listOf(report, legacy))
        check(heldExplanation(report).contains("unconfirmed write"))
        check(heldExplanation(report).contains("source not ready"))
        check(decodeHoldReasons(holds.encode(), 8) == null)
        check(decodeHoldReasons("1,2,3,4,5,-1", 14) == null)
        check(decodeHoldReasons("1,2,3,x,4,5", 15) == null)
        check(decodeHoldReasons("1,2,3,4,5", 15) == null)
        check(decodeHoldReasons("-", 0) == null)
        check(runCatching { holds.record(AutomaticSleepAction.INSERT_NEW) }.isFailure)
        val labels = SyncTrigger.entries.map(::triggerLabel)
        check(labels.distinct().size == SyncTrigger.entries.size)
        check(syncTrigger("untrusted") == SyncTrigger.UNKNOWN)
    }

    @Test
    fun previewStatusNeverImpliesNewWriteConsent() {
        check(previewConnectionLabel(ScreenState(), SyncUiState()).contains("connect"))
        check(previewConnectionLabel(ScreenState(), SyncUiState(enabled = true)).contains("existing"))
        check(previewConnectionLabel(ScreenState(connected = true), SyncUiState()).contains("authorized"))
        check(previewConnectionLabel(ScreenState(boundReadOnly = true), SyncUiState()).contains("Read-only"))
        val preview = Preview(testSleep(), Decision(Action.INSERT))
        check(previewDecisionLabel(preview, true).contains("Connect manually"))
        check(previewDecisionLabel(preview, false) == "Import sleep")
    }
}
