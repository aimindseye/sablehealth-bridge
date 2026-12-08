package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.SyncJournalState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M8SleepReservationTest {
    @Test
    fun stoppedGenerationCannotReserveAndNewGenerationRetainsJournal() {
        val prefs = syncPreferences(RuntimeEnvironment.getApplication())
        val settings = SyncSettings(prefs)
        val journal = SyncJournal(prefs)
        val fixture = syncConsent()
        val session = syncFixture()
        val first = settings.enable(fixture.salt, fixture.binding, fixture.minutes)
        settings.stop()
        val denied = runCatching { reserveAutomaticSleep(settings, journal, first, session) }.exceptionOrNull()
        check(denied is SyncHalt && denied.status == SyncStatus.PAUSED)
        check(journal.state(session) == SyncJournalState.UNSEEN)
        val second = settings.enable(fixture.salt, fixture.binding, fixture.minutes)
        reserveAutomaticSleep(settings, journal, second, session)
        check(journal.state(session) == SyncJournalState.UNRESOLVED_ATTEMPT)
        check(runCatching { reserveAutomaticSleep(settings, journal, second, session) }.isFailure)
        settings.stop()
        val third = settings.enable(fixture.salt, fixture.binding, fixture.minutes)
        check(runCatching { reserveAutomaticSleep(settings, journal, third, session) }.isFailure)
        check(journal.state(session) == SyncJournalState.UNRESOLVED_ATTEMPT)
    }
}
