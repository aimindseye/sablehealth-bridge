package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class M53PresentationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun homeSurfaceInheritsReadableContentAndAppearancePersists() {
        val store = compose.activity.getSharedPreferences("m53-theme", Context.MODE_PRIVATE)
        store.edit().clear().commit()
        val ui = BridgeUiPreferences(store, existingInstall = true)
        ui.chooseAppearance(BridgeAppearance.DARK)
        compose.setContent {
            BridgeTheme(ui.appearance) {
                M53HomeSurface {
                    val colors = MaterialTheme.colorScheme
                    val foreground = LocalContentColor.current
                    check(foreground == colors.onBackground)
                    val brighter = maxOf(foreground.luminance(), colors.background.luminance())
                    val darker = minOf(foreground.luminance(), colors.background.luminance())
                    Column {
                        Text(if ((brighter + 0.05f) / (darker + 0.05f) >= 4.5f) "Readable" else "Low contrast")
                        M53Appearance(ui)
                    }
                }
            }
        }
        compose.onNodeWithText("Readable").assertIsDisplayed()
        compose.onNodeWithTag("m53-appearance-DARK").assertIsSelected()
        compose.onNodeWithTag("m53-appearance-LIGHT").performClick()
        compose.onNodeWithText("Readable").assertIsDisplayed()
        compose.onNodeWithTag("m53-appearance-LIGHT").assertIsSelected()
        compose.runOnIdle { check(BridgeUiPreferences(store).appearance == BridgeAppearance.LIGHT) }
        compose.onNodeWithTag("m53-appearance-SYSTEM").performClick()
        compose.onNodeWithText("Readable").assertIsDisplayed()
        compose.onNodeWithTag("m53-appearance-SYSTEM").assertIsSelected()
    }
}
