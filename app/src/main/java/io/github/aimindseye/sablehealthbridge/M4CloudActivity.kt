package io.github.aimindseye.sablehealthbridge

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.m4ScopeAccepted
import io.github.aimindseye.sablehealthbridge.core.m4Window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

private const val M4_REFRESH_MS = 2000L
private const val M4_VISIBLE_RUNS = 3

private data class M4Preview(
    val oxygen: M4Batch,
    val energy: M4Batch,
    val summary: io.github.aimindseye.sablehealthbridge.core.M4Summary,
    val samsung: Pair<Int, Int>,
)

/** Separate M4 consent and preview. Existing sleep and ring screens, worker and permissions unchanged. */
class M4CloudActivity : ComponentActivity() {
    private val auth by lazy { Identity.getAuthorizationClient(this) }
    private val state by lazy { M4State(this) }
    private var access: String? = null
    private var binding: String? = null
    private var busy by mutableStateOf(false)
    private var ready by mutableStateOf(false)
    private var connected by mutableStateOf(false)
    private var energyReady by mutableStateOf(false)
    private var enabled by mutableStateOf(false)
    private var message by mutableStateOf("New cloud sync is off until explicitly enabled.")
    private var details by mutableStateOf("")
    private var status by mutableStateOf("")
    private var history by mutableStateOf("")
    private var job: Job? = null
    private var requestId = 0L
    private var pendingPermission = false
    private var pendingEnergy = false
    private val consent =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == RESULT_OK && busy) {
                runCatching { auth.getAuthorizationResultFromIntent(requireNotNull(result.data)) }
                    .onSuccess(::accept)
                    .onFailure { fail("Authorization not completed") }
            } else {
                fail("Authorization cancelled")
            }
        }
    private val permission =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
            if (pendingPermission) {
                pendingPermission = false
                val required = if (pendingEnergy) m4OxygenPermissions + m4EnergyPermissions else m4OxygenPermissions
                if (granted.containsAll(required)) {
                    enable(true, pendingEnergy)
                } else {
                    fail("Required measurement and background permissions not granted")
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = BridgeUiPreferences(getSharedPreferences("sbr_ui", MODE_PRIVATE))
        refresh()
        setContent {
            LaunchedEffect(Unit) {
                while (true) {
                    refresh()
                    delay(M4_REFRESH_MS)
                }
            }
            BridgeTheme(ui.appearance) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        Modifier.safeDrawingPadding().padding(8.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("Google Health cloud", style = MaterialTheme.typography.titleLarge)
                        Text(message)
                        Text(status, style = MaterialTheme.typography.bodySmall)
                        if (!enabled) {
                            M4Button(if (connected) "Reconnect" else "Authorize read access", !busy, ::connect)
                            M4Button("Preview seven days", connected && !busy, ::preview)
                            Text(details, style = MaterialTheme.typography.bodySmall)
                            M4Button("Enable summaries only", ready && !busy, { enable(false, false) })
                            M4Button("Enable SpO₂ + summaries", ready && !busy, { requestImports(false) })
                            M4Button("Enable SpO₂ + active calories + summaries", ready && energyReady && !busy, { requestImports(true) })
                        } else {
                            M4Button("Sync now", !busy, { message = requestM4Sync(this@M4CloudActivity, state) })
                            M4Button("Stop new cloud sync", true, ::disconnect)
                        }
                        Text(
                            "Samsung imports: preview only. No step records written. " +
                                "Active calories require live conversion and explicit consent.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(history, style = MaterialTheme.typography.bodySmall)
                        M4Button("Clear local session", true, ::disconnect)
                        M4Button("Back", true, { finish() })
                    }
                }
            }
        }
    }

    private fun refresh() {
        enabled = state.current() != null
        val report = state.report()
        val last = state.lastSuccess().takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).toString() } ?: "Not yet completed"
        val cached = state.cacheStore.cached().firstOrNull()
        history =
            state.history().take(M4_VISIBLE_RUNS).joinToString("\n", prefix = "Recent runs\n") {
                "${Instant.ofEpochMilli(it.finished)} · ${it.status.name} · ${it.inserted} inserted"
            }
        status = "${report.status.name} · inserted ${report.inserted} · existing ${report.existing} · held ${report.held}\n" +
            "Last successful run: $last\n" + (
                cached?.let {
                    "Provider steps (${it.summary.day}): ${it.summary.steps ?: "no data"}; " +
                        "${it.status.name}, ${it.summary.freshness(Instant.now())}"
                } ?: "No available summary"
            )
    }

    private fun connect() {
        if (busy || enabled) return
        access = null
        binding = null
        connected = false
        ready = false
        energyReady = false
        details = ""
        busy = true
        message = "Requesting activity and measurement read access…"
        val generation = ++requestId
        runCatching {
            auth
                .authorize(m4Request())
                .addOnSuccessListener(this) { result ->
                    if (generation == requestId) {
                        if (result.hasResolution()) {
                            launchM4Consent(result, consent, ::fail)
                        } else {
                            accept(result)
                        }
                    }
                }.addOnFailureListener(this) { if (generation == requestId) fail("Google authorization failed") }
        }.onFailure { fail("Authorization unavailable") }
    }

    private fun accept(result: AuthorizationResult) {
        val token = result.accessToken
        if (!m4ScopeAccepted(result.grantedScopes.orEmpty(), token)) {
            fail("Required read-only scopes not confirmed")
            return
        }
        val generation = requestId
        job =
            lifecycleScope.launch {
                try {
                    val salt = state.salt()
                    val account = withContext(Dispatchers.IO) { readAccountBinding(requireNotNull(token), salt) }
                    if (generation != requestId) return@launch
                    state.bind(account)
                    binding = account
                    access = token
                    connected = true
                    message = "Google account bound. Preview before enabling new sync."
                    busy = false
                } catch (
                    cancelled: CancellationException,
                ) {
                    throw cancelled
                } catch (_: Exception) {
                    fail("Account not confirmed or changed; existing journal retained")
                }
            }
    }

    private fun preview() {
        val (token, account) = access?.let { token -> binding?.let { token to it } } ?: return
        if (busy || enabled) return
        busy = true
        ready = false
        energyReady = false
        message = "Reading seven calendar days…"
        val generation = requestId
        job =
            lifecycleScope.launch {
                try {
                    val salt = state.salt()
                    val now = Instant.now()
                    val zone = ZoneId.systemDefault()
                    val results =
                        withContext(Dispatchers.IO) {
                            check(readAccountBinding(token, salt) == account)
                            val api = M4CloudApi(token)
                            val oxygen = api.batch(M4Metric.OXYGEN, m4Window(now, zone), zone)
                            val energy = api.batch(M4Metric.ENERGY, m4Window(now, zone), zone)
                            val summary = api.steps(now.atZone(zone).toLocalDate().minusDays(1), zone, Instant.now())
                            check(readAccountBinding(token, salt) == account)
                            M4Preview(oxygen, energy, summary, api.samsungPresence(m4Window(now, zone), zone))
                        }
                    if (generation != requestId) return@launch
                    details = "Fitbit SpO₂: ${results.oxygen.records.size}; held ${results.oxygen.held}.\n" +
                        "Energy preview: ${results.energy.records.size}; held ${results.energy.held}.\n" +
                        "Samsung raw step records: ${results.samsung.first}; daily SpO₂: ${results.samsung.second}.\n" +
                        "Other sources held: ${results.oxygen.other + results.energy.other}.\n" +
                        "Previous day steps: ${results.summary.steps ?: "no data"}."
                    ready = results.oxygen.invalid == 0 && results.energy.invalid == 0
                    energyReady = ready && m4EnergyRoundTrip(results.energy.records, account)
                    val conversion = if (energyReady) "passed" else "not qualified"
                    message =
                        if (ready) {
                            "Preview complete. No writes yet. Active energy conversion: $conversion."
                        } else {
                            "Malformed or out-of-window records held; sync not enabled."
                        }
                    busy = false
                } catch (
                    cancelled: CancellationException,
                ) {
                    throw cancelled
                } catch (_: Exception) {
                    if (generation == requestId) fail("Preview incomplete; no writes")
                }
            }
    }

    private fun requestImports(energy: Boolean) {
        val unavailable = !ready || busy || enabled
        if (unavailable || (energy && !energyReady)) return
        busy = true
        pendingPermission = true
        pendingEnergy = energy
        val requested = if (energy) m4OxygenPermissions + m4EnergyPermissions else m4OxygenPermissions
        runCatching { permission.launch(requested) }.onFailure {
            pendingPermission = false
            fail("Permissions unavailable")
        }
    }

    private fun enable(
        oxygen: Boolean,
        energy: Boolean,
    ) {
        val (token, account) = access?.let { token -> binding?.let { token to it } } ?: return
        val unavailable = !ready || enabled
        if (unavailable || (energy && !energyReady)) return
        busy = true
        val generation = requestId
        job =
            lifecycleScope.launch {
                try {
                    check(withContext(Dispatchers.IO) { readAccountBinding(token, state.salt()) } == account)
                    if (generation != requestId) return@launch
                    val grant = state.enable(account, oxygen, energy)
                    m4Schedule(this@M4CloudActivity, grant, true)
                    access = null
                    binding = null
                    ready = false
                    connected = false
                    message = "Cloud sync enabled. Android scheduling is best effort."
                    busy = false
                    refresh()
                } catch (
                    cancelled: CancellationException,
                ) {
                    throw cancelled
                } catch (
                    _: Exception,
                ) {
                    runCatching {
                        state.stop()
                        m4Cancel(this@M4CloudActivity)
                    }
                    fail("Unable to enable sync")
                }
            }
    }

    private fun disconnect() {
        requestId++
        pendingPermission = false
        pendingEnergy = false
        job?.cancel()
        access = null
        binding = null
        ready = false
        connected = false
        busy = false
        details = ""
        message =
            if (runCatching {
                    state.stop()
                    m4Cancel(this)
                }.isSuccess
            ) {
                "Stopped and local summary cleared. Journal retained; Google grant unchanged."
            } else {
                "Stop could not be confirmed; check settings before retrying."
            }
        refresh()
    }

    private fun fail(reason: String) {
        access = null
        binding = null
        connected = false
        ready = false
        energyReady = false
        busy = false
        message = reason
    }

    override fun onDestroy() {
        requestId++
        job?.cancel()
        access = null
        binding = null
        super.onDestroy()
    }
}

@Composable
private fun M4Button(
    label: String,
    enabled: Boolean,
    click: () -> Unit,
) {
    TextButton(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label) }
}

private fun requestM4Sync(
    context: android.content.Context,
    state: M4State,
): String {
    val grant = state.current() ?: return "Sync is off"
    return if (runCatching { m4Schedule(context, grant, true) }.isSuccess) "Sync requested" else "Scheduling failed"
}

private fun launchM4Consent(
    result: AuthorizationResult,
    launcher: androidx.activity.result.ActivityResultLauncher<IntentSenderRequest>,
    fail: (String) -> Unit,
) {
    runCatching { launcher.launch(IntentSenderRequest.Builder(requireNotNull(result.pendingIntent)).build()) }
        .onFailure { fail("Unable to open consent") }
}
