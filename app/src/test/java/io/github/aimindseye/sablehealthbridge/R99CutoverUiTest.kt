package io.github.aimindseye.sablehealthbridge

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class R99CutoverUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun independentChoicesAreOffByDefaultAndExplicit() {
        val choices = mutableStateOf(R99Choices())
        val enabled = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    R99SourceControls(choices.value, enabled.value) { choices.value = it }
                }
            }
        }
        compose.onNodeWithTag("r99-samsung-independent").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("r99-fitbit-independent").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle {
            check(choices.value == R99Choices())
            enabled.value = true
        }
        compose.onNodeWithTag("r99-samsung-independent").performScrollTo().performClick()
        compose.runOnIdle { check(choices.value == R99Choices(samsung = true)) }
        compose.onNodeWithTag("r99-fitbit-independent").performScrollTo().performClick()
        compose.runOnIdle { check(choices.value == R99Choices(samsung = true, fitbit = true)) }
    }
}
