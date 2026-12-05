package io.github.aimindseye.sablehealthbridge

import android.Manifest
import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M8RingGuardTest {
    private val context = RuntimeEnvironment.getApplication()
    private val state = M8RingState(context)
    private val registration = RegisteredRing("02:00:00:00:00:08", UUID.randomUUID().toString())

    @Test
    fun changedLocalClockAndUnavailableBackgroundAccessHold() =
        runBlocking {
            val otherZone = if (ZoneId.systemDefault().id == "Asia/Tokyo") ZoneOffset.UTC else ZoneId.of("Asia/Tokyo")
            val old = state.enable(registration, otherZone, true)
            shadowOf(context).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
            check(runCatching { m8RingGuard(context, state, old) }.isFailure)
            state.stop()
            val current = state.enable(registration, ZoneOffset.UTC, false)
            check(!backgroundReadAvailable(context))
            check(runCatching { m8RingGuard(context, state, current) }.isFailure)
            check(state.current() == current)
        }

    @Test
    fun incompletePersistedConsentAndMalformedJournalFailClosed() {
        val prefs = context.getSharedPreferences(M8_RING_PREFS, Context.MODE_PRIVATE)
        val journal = context.getSharedPreferences(M8_RING_JOURNAL, Context.MODE_PRIVATE)
        state.enable(registration, ZoneOffset.UTC, false)
        prefs.edit().remove("registration").commit()
        check(state.current() == null)
        prefs
            .edit()
            .putString("registration", registration.id)
            .remove("zone")
            .commit()
        check(state.current() == null)
        state.stop()
        journal.edit().putString("unexpected", "RESERVED").commit()
        check(runCatching { state.reserveManual("day_1") }.isFailure)
        check(!journal.contains("day_1"))
    }
}
