package io.github.aimindseye.sablehealthbridge

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M8RingAttemptTest {
    @Test
    fun markerOnlyFollowsCurrentCompletedAttemptAndIsClearedOnStop() {
        val context = RuntimeEnvironment.getApplication()
        val state = M8RingState(context)
        val ring = RegisteredRing("02:00:00:00:00:08", UUID.randomUUID().toString())
        check(m8RingDisplayStatus(context) == "Off")
        val first = state.enable(ring, ZoneOffset.UTC, false)
        check(m8RingDisplayStatus(context) == "Scheduled; no completed run yet")
        state.report(first, "Held: fixture", 1)
        check(m8RingDisplayStatus(context).startsWith("Held: fixture\nLast automatic attempt: "))
        check(m8RingDisplayStatus(context).endsWith("1 day(s) ago"))
        state.stop()
        check(m8RingDisplayStatus(context) == "Stopped")
        val next = state.enable(ring, ZoneOffset.UTC, false)
        state.report(first, "Stale", 2)
        check(m8RingDisplayStatus(context) == "Scheduled; no completed run yet")
        state.report(next, "Completed day: 1 records verified", 2)
        check(m8RingDisplayStatus(context).endsWith("2 day(s) ago"))
    }
}
