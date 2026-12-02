package io.github.aimindseye.sablehealthbridge

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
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
}
