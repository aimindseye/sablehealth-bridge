package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.aimindseye.sablehealthbridge.core.decodeM8Recovery
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M8RecoveryStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val sleep = syncPreferences(context)
    private val ring = context.getSharedPreferences(M8_RING_PREFS, Context.MODE_PRIVATE)
    private val ringJournal = context.getSharedPreferences(M8_RING_JOURNAL, Context.MODE_PRIVATE)
    private val cloud = context.getSharedPreferences("sbr_m4_sync", Context.MODE_PRIVATE)
    private val cloudJournal = context.getSharedPreferences("sbr_m4_journal", Context.MODE_PRIVATE)
    private val archive = context.getSharedPreferences(M8_RECOVERY_PREFS, Context.MODE_PRIVATE)
    private val sleepId = "seen_sb-r1-" + "a".repeat(64)
    private val ringId = "day_1796342400"
    private val cloudId = "m4-v1-" + "b".repeat(64)
    private val cloudValue = "c".repeat(64) + ":RESERVED"

    @Test
    fun stateStopRotationAndDurableReservations() {
        val state = M8RingState(context)
        val registration = RegisteredRing("00:11:22:33:44:55", UUID.randomUUID().toString())
        check(state.current() == null && state.status() == "Off" && state.cursor() == 1)
        val consent = state.enable(registration, ZoneOffset.UTC, false)
        check(state.current() == consent)
        check(runCatching { state.enable(registration, ZoneOffset.UTC, false) }.isFailure)
        state.report(consent, "Held", 7)
        check(state.status() == "Held" && state.cursor() == 1)
        check(!state.attempted(ringId))
        state.reserve(consent, ringId)
        check(M8RingState(context).attempted(ringId))
        check(state.attempted("day_1796342401"))
        check(runCatching { state.reserve(consent, ringId) }.isFailure)
        check(runCatching { state.reserveManual("day_1") }.isFailure)
        state.confirm(ringId)
        check(ringJournal.getString(ringId, null) == "CONFIRMED")
        state.stop()
        state.report(consent, "Stale", 2)
        check(state.current() == null && state.status() == "Stopped")
        check(runCatching { state.reserve(consent, "day_1") }.isFailure)
        state.reserveManual("day_1")
        check(state.attempted("day_1"))
        check(runCatching { state.confirm("day_2") }.isFailure)
        check(runCatching { state.reserveManual("unknown") }.isFailure)
        ring.edit().putInt("cursor", 99).commit()
        check(state.cursor() == 1)
    }

    @Test
    fun backupRestoresSafetyButNotRegistrationOrConsent() {
        sleep
            .edit()
            .putString(sleepId, "PREVIOUSLY_CONFIRMED")
            .putInt("minutes", 60)
            .commit()
        ringJournal.edit().putString(ringId, "RESERVED").commit()
        cloudJournal.edit().putString(cloudId, cloudValue).commit()
        cloud.edit().putString("binding", "not-exported").commit()
        val store = bridgeBackupStore(context)
        val values = store.snapshot()
        val rows = decodeM8Recovery(values.filterKeys { it.startsWith("recovery/") })
        check(rows.size == 3 && "not-exported" !in values.values)
        listOf(sleep, ringJournal, cloud, cloudJournal).forEach { it.edit().clear().commit() }
        check(runCatching { store.restore("sync", values) }.isFailure)
        store.restore("recovery", values)
        store.restore("sync", values)
        check(sleep.getInt("minutes", 0) == 60 && !sleep.contains("generation"))
        check(sleep.getString(sleepId, null) == "PREVIOUSLY_CONFIRMED")
        check(ringJournal.getString(ringId, null) == "RESERVED" && !ring.contains("generation"))
        check(archive.getString(cloudId, null) == cloudValue && cloudJournal.all.isEmpty())
        check(!cloud.contains("binding"))
        sleep.edit().putString(sleepId, "UNRESOLVED_ATTEMPT").commit()
        store.restore("recovery", values)
        check(sleep.getString(sleepId, null) == "UNRESOLVED_ATTEMPT")
        val legacy = values.filterKeys { !it.startsWith("recovery/") }
        store.validate(legacy)
        store.restore("sync", legacy)
        check(runCatching { store.restore("recovery", legacy) }.isFailure)
        cloud.edit().putString("generation", "active").commit()
        check(runCatching { store.snapshot() }.isFailure)
        check(runCatching { store.restore("recovery", values) }.isFailure)
    }
}
