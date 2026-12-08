package io.github.aimindseye.sablehealthbridge

import android.content.Context
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M8ArchivedWriteGuardTest {
    @Test
    fun restoredArchiveBlocksMeasurementWritesButAllowsReadOnlySummaries() {
        val context = RuntimeEnvironment.getApplication()
        val archive = context.getSharedPreferences(M8_RECOVERY_PREFS, Context.MODE_PRIVATE)
        val rowId = "m4-v1-" + "b".repeat(64)
        val rowValue = "c".repeat(64) + ":RESERVED"
        archive.edit().putString(rowId, rowValue).commit()
        val state = M4State(context)
        state.salt()
        val binding = "a".repeat(64)
        check(runCatching { state.enable(binding, oxygen = true, energy = false) }.isFailure)
        check(runCatching { state.enable(binding, oxygen = false, energy = true) }.isFailure)
        check(state.current() == null)
        val consent = state.enable(binding, oxygen = false, energy = false)
        check(!consent.oxygen && !consent.energy)
        check(state.current() == consent)
        state.stop()
        check(archive.getString(rowId, null) == rowValue)
    }
}
