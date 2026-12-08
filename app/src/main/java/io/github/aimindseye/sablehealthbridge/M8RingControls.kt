package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import io.github.aimindseye.sablehealthbridge.core.R99Cutover
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

private const val M8_REFRESH_MS = 2000L

internal class M8RingControlPorts(
    val schedule: suspend (Context, M8RingConsent) -> Unit = ::m8ScheduleRing,
    val stop: (Context) -> Unit = ::m8StopRing,
) {
    suspend fun enableRing(
        context: Context,
        state: M8RingState,
        registration: RegisteredRing?,
        preview: RingReadResult?,
        choices: R99Choices,
    ): String? =
        try {
            val selected = checkNotNull(preview).day.day.zone
            val cutover = R99Cutover.begin(Instant.now(), selected, choices.samsung, choices.fitbit)
            val consent = state.enable(checkNotNull(registration), selected, selected != ZoneOffset.UTC, cutover)
            schedule(context, consent)
            m8RingDisplayStatus(context)
        } catch (cancelled: CancellationException) {
            runCatching { stop(context) }
            throw cancelled
        } catch (_: Exception) {
            runCatching { stop(context) }
            null
        }
}

@Composable
internal fun M8RingControls(
    registration: RegisteredRing?,
    preview: RingReadResult?,
    busy: Boolean,
    ports: M8RingControlPorts = M8RingControlPorts(),
    grant: () -> Unit,
) {
    val context = LocalContext.current
    val state = remember(context) { M8RingState(context) }
    var enabled by remember { mutableStateOf(state.current() != null) }
    var status by remember { mutableStateOf(m8RingDisplayStatus(context)) }
    val scope = rememberCoroutineScope()
    var scheduling by remember { mutableStateOf(false) }
    var confirmed by remember(preview) { mutableStateOf(false) }
    var choices by remember(preview) { mutableStateOf(R99Choices()) }
    LaunchedEffect(state) {
        while (true) {
            enabled = state.current() != null
            status = m8RingDisplayStatus(context)
            delay(M8_REFRESH_MS)
        }
    }
    Text("Automatic native steps & pulse", modifier = Modifier.testTag("m8-ring-automatic"))
    Text(status, modifier = Modifier.testTag("m8-ring-status"))
    Text("One completed day per hourly job; overlap and uncertain writes are held. Sleep/oxygen remain previews.")
    if (enabled) {
        M8CutoverDate(state)
        TextButton(onClick = {
            runCatching { ports.stop(context) }
                .onSuccess {
                    enabled = false
                    status = m8RingDisplayStatus(context)
                }.onFailure { status = "Stop not confirmed" }
        }, enabled = !scheduling) { Text("Stop automatic ring sync") }
    } else {
        val available = !busy && !scheduling
        val canReview = preview != null && available
        TextButton(
            onClick = grant,
            enabled = registration != null && available,
        ) { Text("Grant background ring access") }
        M8RingConfirmation(confirmed, canReview) { confirmed = it }
        R99SourceControls(choices, canReview) { choices = it }
        val complete = preview?.stepsComplete == true && preview.pulseComplete
        val eligible = registration != null && complete && available && confirmed
        TextButton(onClick = {
            scheduling = true
            scope.launch {
                try {
                    val result = ports.enableRing(context, state, registration, preview, choices)
                    if (result != null) enabled = true
                    status = result ?: "Scheduling not confirmed"
                } finally {
                    scheduling = false
                }
            }
        }, enabled = eligible) { Text("Enable automatic ring sync") }
    }
}

@Composable
private fun M8CutoverDate(state: M8RingState) {
    state.current()?.cutover?.let {
        Text("First eligible day: ${it.firstStart.atZone(ZoneId.of(it.zone)).toLocalDate()}")
    }
}

@Composable
private fun M8RingConfirmation(
    confirmed: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row {
        Checkbox(
            checked = confirmed,
            onCheckedChange = onChange,
            enabled = enabled,
            modifier = Modifier.testTag("m8-ring-confirm"),
        )
        Text("Verified day and clock; other ring writers paused")
    }
}
