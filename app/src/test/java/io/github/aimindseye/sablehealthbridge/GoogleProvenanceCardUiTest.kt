package io.github.aimindseye.sablehealthbridge

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class GoogleProvenanceCardUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun routeCardsExpandIndependentlyAndKeepMissingMetadataExplicit() {
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    GoogleProvenanceCards(
                        "ORIGINAL: COMPLETE\nNO_RECORDS\n\n" +
                            "GOOGLE_WEARABLES: PARTIAL\nfixture\n\nGOOGLE_SOURCES: READ_ERROR",
                    )
                }
            }
        }
        compose.onNodeWithText("Original sleep records · Complete").performScrollTo().performClick()
        compose.onNodeWithText("No records returned").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Google wearables · Partial · page limit").performScrollTo().performClick()
        compose.onNodeWithText("No records returned").assertDoesNotExist()
        compose.onNodeWithText("fixture").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Google wearables · Partial · page limit").performScrollTo().performClick()
        compose.onNodeWithText("fixture").assertDoesNotExist()
        compose.onNodeWithText("Google sources · Read error").performScrollTo().performClick()
        compose.onNodeWithText("No additional metadata").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("All sources · Not observed").performScrollTo().performClick()
        compose.onNodeWithText("No additional metadata").performScrollTo().assertIsDisplayed()
    }
}
