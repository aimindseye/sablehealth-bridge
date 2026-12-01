package io.github.aimindseye.sablehealthbridge

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RingProbeEntryTest {
    @get:Rule
    val compose = createAndroidComposeRule<RingProbeActivity>()

    @Test
    fun entryDoesNotConnectAndBackFinishes() {
        compose.onNodeWithText("Ring probe: READY").assertIsDisplayed()
        compose.onNodeWithText("Find R02_F103").assertIsEnabled()
        compose.onNodeWithText("Inspect selected ring").assertIsNotEnabled()
        val activity = compose.activity
        compose.onNodeWithText("Back", substring = false).performClick()
        compose.waitUntil(timeoutMillis = 5000) { activity.isFinishing }
    }
}
