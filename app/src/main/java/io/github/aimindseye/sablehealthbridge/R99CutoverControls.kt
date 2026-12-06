package io.github.aimindseye.sablehealthbridge

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

internal data class R99Choices(
    val samsung: Boolean = false,
    val fitbit: Boolean = false,
)

@Composable
internal fun R99SourceControls(
    choices: R99Choices,
    enabled: Boolean,
    changed: (R99Choices) -> Unit,
) {
    Text("Future full days only, starting tomorrow in the selected clock. Historical days stay unchanged.")
    Text("Confirm independent writers only after checking their actual routes. Unknown or ring records still hold.")
    Row {
        Checkbox(
            checked = choices.samsung,
            onCheckedChange = { changed(choices.copy(samsung = it)) },
            enabled = enabled,
            modifier = Modifier.testTag("r99-samsung-independent"),
        )
        Text("Samsung Health: verified independent Galaxy Watch steps/pulse only")
    }
    Row {
        Checkbox(
            checked = choices.fitbit,
            onCheckedChange = { changed(choices.copy(fitbit = it)) },
            enabled = enabled,
            modifier = Modifier.testTag("r99-fitbit-independent"),
        )
        Text("Google Health: verified independent Fitbit Air steps/pulse only, no ring round trip")
    }
    Text("Leave either option unchecked if uncertain. Stop and review if another ring writer resumes.")
}
