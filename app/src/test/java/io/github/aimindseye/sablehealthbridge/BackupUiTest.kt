package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun passwordAndSelectiveConfirmationAreExplicit() {
        val prefs = compose.activity.getSharedPreferences("backup-ui-test", Context.MODE_PRIVATE)
        prefs
            .edit()
            .clear()
            .putString("appearance", "dark")
            .commit()
        val group =
            BackupGroup(
                BackupCategory("ui", "Appearance", "Fixture"),
                prefs,
                { key -> if (key == "appearance") backupString { it in setOf("dark", "light") } else null },
            )
        val store = PreferenceBackupStore(listOf(group))
        val session = BackupSession(store)
        val files = BackupFiles(compose.activity.contentResolver, "fixture", store)
        var changed = false
        var closed = false
        compose.setContent {
            MaterialTheme { BackupScreen(session, files, "fixture.sablebackup", { changed = true }, { closed = true }) }
        }
        compose.onNodeWithText("Create encrypted backup").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("backup-password").performScrollTo().performTextInput("fixture passphrase")
        compose.onNodeWithText("Open encrypted backup").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("backup-confirmation").performScrollTo().performTextInput("fixture passphrase")
        compose.onNodeWithText("Create encrypted backup").performScrollTo().assertIsEnabled()
        val data = store.snapshot()
        prefs.edit().putString("appearance", "light").commit()
        runBlocking { session.transfer(false) { data } }
        compose.onNodeWithText("Restore Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Restore Appearance?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        check(prefs.getString("appearance", "") == "light")
        compose.onNodeWithText("Restore Appearance").performScrollTo().performClick()
        compose.onNodeWithText("Restore", substring = false).performClick()
        compose.waitUntil(timeoutMillis = 5000) { changed }
        check(prefs.getString("appearance", "") == "dark")
        compose.onNodeWithText("Discard restore preview").performScrollTo().performClick()
        compose.onNodeWithText("Restore Appearance").assertDoesNotExist()
        compose.onNodeWithText("Back to Settings").performScrollTo().performClick()
        check(closed)
    }
}
