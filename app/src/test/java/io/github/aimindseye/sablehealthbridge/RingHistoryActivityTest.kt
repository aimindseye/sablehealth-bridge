package io.github.aimindseye.sablehealthbridge

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.health.connect.client.records.Record
import androidx.lifecycle.Lifecycle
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class RingHistoryActivityTest {
    @get:Rule
    val compose = createAndroidComposeRule<RingHistoryActivity>()

    @Test
    fun registeredRingRequiresPermissionAndForgetNeedsConfirmation() {
        val app = RuntimeEnvironment.getApplication()
        val registry = RingRegistry(app)
        compose.runOnIdle {
            registry.forget()
            registry.register("02:00:00:00:00:08")
            shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        }
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Registered ring").assertIsDisplayed()
        compose.onNodeWithText("Read selected day").assertIsEnabled().performClick()
        compose.onNodeWithText("Not confirmed.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Import closed day").assertDoesNotExist()
        compose.onNodeWithText("Forget registration").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        check(registry.get() != null)
        compose.onNodeWithText("Forget registration").performScrollTo().performClick()
        compose.onNodeWithText("Forget", substring = false).performClick()
        check(registry.get() == null)
        compose.onNodeWithText("Read selected day").assertIsNotEnabled()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("Read selected day").assertIsNotEnabled()
    }

    @Test
    fun confirmedPreviewImportsThroughProductionActivityAndOverlapStopsRepeat() {
        val app = RuntimeEnvironment.getApplication()
        val registry = RingRegistry(app)
        val store = PreviewStore()
        compose.runOnIdle {
            registry.forget()
            registry.register("02:00:00:00:00:09")
            shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
            val adapter = requireNotNull(app.getSystemService(BluetoothManager::class.java).adapter)
            shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
        }
        compose.activityRule.scenario.recreate()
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
        compose.onNodeWithTag("ring-clock-local").performClick()
        compose.onNodeWithText("Read selected day").performClick()
        compose.onNodeWithText("History preview ready; nothing imported").assertIsDisplayed()
        check(store.writes == 0)
        compose.onNodeWithTag("ring-clock-local").performScrollTo().performClick()
        compose.onNodeWithText("Import closed day").assertDoesNotExist()
        compose.onNodeWithTag("ring-clock-local").performScrollTo().performClick()
        compose.onNodeWithText("Read selected day").performScrollTo().performClick()
        compose.onNodeWithText("History preview ready; nothing imported").performScrollTo().assertIsDisplayed()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("Import closed day").assertDoesNotExist()
        compose.onNodeWithText("Read selected day").performScrollTo().performClick()
        confirmImport()
        compose
            .onNodeWithText("1 records imported; metadata and independent readback verified.")
            .performScrollTo()
            .assertIsDisplayed()
        check(store.writes == 1)
        compose.onNodeWithText("Read selected day").performScrollTo().performClick()
        compose.onNodeWithText("Native day already attempted; import disabled").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("ring-import-confirmation").performScrollTo().performClick()
        compose.onNodeWithText("Import closed day").performScrollTo().assertIsNotEnabled()
        check(store.writes == 1)
    }

    private fun confirmImport() {
        compose.onNodeWithTag("ring-import-confirmation").performScrollTo().performClick()
        compose
            .onNodeWithText("Import closed day")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
    }

    private class PreviewStore : RingHistoryStore {
        var writes = 0

        override suspend fun granted(): Boolean = true

        override suspend fun overlaps(day: RingDay): Boolean = writes > 0

        override suspend fun verifyIndependent(
            day: RingDay,
            records: List<Record>,
        ): Boolean = writes == 1 && records.size == 1

        override suspend fun insert(records: List<Record>) {
            check(records.size == 1)
            writes++
        }
    }
}
