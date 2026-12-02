package io.github.aimindseye.sablehealthbridge

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal data class ProvenanceCard(
    val title: String,
    val status: String,
    val details: String,
)

internal fun provenanceCards(report: String): List<ProvenanceCard> =
    ProvenanceRoute.entries.map { route ->
        val title =
            when (route) {
                ProvenanceRoute.ORIGINAL -> "Original sleep records"
                ProvenanceRoute.GOOGLE_WEARABLES -> "Google wearables"
                ProvenanceRoute.GOOGLE_SOURCES -> "Google sources"
                ProvenanceRoute.ALL_SOURCES -> "All sources"
            }
        val prefix = "${route.name}: "
        val block = report.split("\n\n").firstOrNull { it.startsWith(prefix) }.orEmpty()
        val state = block.lineSequence().first().removePrefix(prefix)
        val status =
            when (state) {
                "COMPLETE" -> "Complete"
                "PARTIAL" -> "Partial · page limit"
                "READ_ERROR" -> "Read error"
                else -> "Not observed"
            }
        ProvenanceCard(title, status, block.substringAfter('\n', ""))
    }

@Composable
internal fun GoogleProvenanceCards(report: String) {
    var expanded by remember(report) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth()) {
        Text("Google wearable provenance", style = MaterialTheme.typography.titleMedium)
        provenanceCards(report).forEach { item ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(6.dp)) {
                    TextButton(onClick = { expanded = if (expanded == item.title) null else item.title }) {
                        Text("${item.title} · ${item.status}")
                    }
                    if (expanded == item.title) Text(item.details.ifBlank { "No additional metadata" })
                }
            }
        }
    }
}
