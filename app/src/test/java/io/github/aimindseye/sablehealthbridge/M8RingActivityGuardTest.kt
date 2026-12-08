package io.github.aimindseye.sablehealthbridge

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.health.connect.client.records.Record
import io.github.aimindseye.sablehealthbridge.core.RingBattery
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingStepSlot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class M8RingActivityGuardTest {
    @get:Rule
    val compose = createAndroidComposeRule<RingHistoryActivity>()

    @Test
    fun backgroundPermissionUnavailableAndManualReadBlocked() {
        val state = M8RingState(RuntimeEnvironment.getApplication())
        val registered = registerFixture()
        check(!backgroundReadAvailable(compose.activity))
        compose.onNodeWithText("Grant background ring access").performScrollTo().performClick()
        compose.onNodeWithText("Background ring access unavailable").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { state.enable(registered, ZoneOffset.UTC, false) }
        compose.onNodeWithText("Read selected day").performScrollTo().performClick()
        compose.onNodeWithText("Stop automatic ring sync before manual review").performScrollTo().assertIsDisplayed()
        check(state.current() != null)
        state.stop()
    }

    @Test
    fun consentEnabledAfterPreviewBlocksManualImport() {
        val state = M8RingState(RuntimeEnvironment.getApplication())
        val registered = registerFixture()
        val store = NoWrites()
        compose.runOnIdle {
            compose.activity.historyReader = { _, day, _ ->
                RingReadResult(
                    RingBattery(90, false),
                    "Fixture",
                    RingDayPreview(day, listOf(RingStepSlot(0, 100, 10)), emptyList()),
                    null,
                    null,
                )
            }
            compose.activity.historyStore = { store }
        }
        compose.onNodeWithTag("ring-clock-local").performScrollTo().performClick()
        compose.onNodeWithText("Read selected day").performScrollTo().performClick()
        compose.onNodeWithText("History preview ready; nothing imported").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("ring-import-confirmation").performScrollTo().performClick()
        compose.runOnIdle { state.enable(registered, ZoneOffset.UTC, false) }
        compose.onNodeWithText("Import closed day").performScrollTo().performClick()
        compose.onNodeWithText("Stop automatic ring sync before manual import").performScrollTo().assertIsDisplayed()
        check(store.calls == 0)
        state.stop()
    }

    private fun registerFixture(): RegisteredRing {
        val app = RuntimeEnvironment.getApplication()
        val registry = RingRegistry(app)
        compose.runOnIdle {
            registry.forget()
            registry.register("02:00:00:00:00:09")
            shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
            val adapter = requireNotNull(app.getSystemService(BluetoothManager::class.java).adapter)
            shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
        }
        compose.activityRule.scenario.recreate()
        return requireNotNull(registry.get())
    }

    private class NoWrites : RingHistoryStore {
        var calls = 0

        override suspend fun granted(): Boolean = true

        override suspend fun overlaps(day: RingDay): Boolean = false

        override suspend fun verifyIndependent(
            day: RingDay,
            records: List<Record>,
        ): Boolean = false

        override suspend fun insert(records: List<Record>) {
            calls++
        }
    }
}
