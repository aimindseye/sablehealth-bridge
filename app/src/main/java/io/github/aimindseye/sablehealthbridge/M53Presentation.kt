package io.github.aimindseye.sablehealthbridge

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Provide a matching background and inherited content color to every compact or advanced page. */
@Composable
internal fun M53HomeSurface(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxSize().testTag("m53-home-surface"),
        color = colors.background,
        contentColor = colors.onBackground,
        content = content,
    )
}

@Composable
internal fun M53Appearance(ui: BridgeUiPreferences) {
    Text("Appearance", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth()) {
        BridgeAppearance.entries.forEach { choice ->
            TextButton(
                onClick = { ui.chooseAppearance(choice) },
                modifier =
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("m53-appearance-${choice.name}")
                        .semantics { selected = ui.appearance == choice },
            ) {
                Text(choice.label)
            }
        }
    }
}
