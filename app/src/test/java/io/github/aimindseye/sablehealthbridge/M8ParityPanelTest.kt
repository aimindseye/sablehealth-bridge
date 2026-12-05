package io.github.aimindseye.sablehealthbridge

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.aimindseye.sablehealthbridge.core.RingBattery
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class M8ParityPanelTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun readOnlyDetailsExpandAndCollapse() {
        val day = RingDay(LocalDate.of(2026, 12, 4), ZoneOffset.UTC)
        val result =
            RingReadResult(
                RingBattery(80, false),
                "Unavailable",
                RingDayPreview(day, emptyList(), emptyList()),
                null,
                null,
            )
        compose.setContent {
            MaterialTheme { Column { M8ParityPanel(result, 1) } }
        }
        compose.onNodeWithText("Read-only protocol evidence; not imported measurements").assertDoesNotExist()
        compose.onNodeWithText("Show parity details").performClick()
        compose.onNodeWithText("Read-only protocol evidence; not imported measurements").assertExists()
        compose.onNodeWithText("HR logging settings: Unverified").assertExists()
        compose.onNodeWithText("Hide parity details").performClick()
        compose.onNodeWithText("HR logging settings: Unverified").assertDoesNotExist()
    }
}
