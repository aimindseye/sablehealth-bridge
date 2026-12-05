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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val M4_REFRESH_MS = 2000L

/** Separate M4 consent and preview. Existing sleep and ring screens, worker and permissions unchanged. */
class M4CloudActivity : ComponentActivity() {
    private val auth by lazy { Identity.getAuthorizationClient(this) }
    private val state by lazy { M4State(this) }
    private var consentGeneration: Long? = null
    private var permissionGeneration: Long? = null
    private val foreground: M4Foreground by lazy { M4Foreground(state, lifecycleScope, ports) }
    private val consent =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val generation = consentGeneration
            consentGeneration = null
            if (generation != null && foreground.authorizationCurrent(generation)) {
                if (result.resultCode == RESULT_OK) {
                    runCatching { auth.getAuthorizationResultFromIntent(requireNotNull(result.data)) }
                        .onSuccess { accept(generation, it) }
                        .onFailure { foreground.authorizationFailure(generation, "Authorization not completed") }
                } else {
                    foreground.authorizationFailure(generation, "Authorization cancelled")
                }
            }
        }
    private val permission =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
            val generation = permissionGeneration
            permissionGeneration = null
            if (generation != null) foreground.permissionsResult(generation, it)
        }
    private val ports: M4ForegroundPorts =
        object : M4ForegroundPorts {
            override fun authorize(generation: Long) {
                auth
                    .authorize(m4Request())
                    .addOnSuccessListener(this@M4CloudActivity) { result ->
                        if (foreground.authorizationCurrent(generation)) resolve(generation, result)
                    }.addOnFailureListener(this@M4CloudActivity) {
                        foreground.authorizationFailure(generation, "Google authorization failed")
                    }
            }

            override suspend fun account(
                token: String,
                salt: String,
            ): String = withContext(Dispatchers.IO) { readAccountBinding(token, salt) }

            override suspend fun preview(
                token: String,
                binding: String,
                salt: String,
            ): M4Preview = withContext(Dispatchers.IO) { readM4Preview(token, binding, salt, summaryOnly = true) }

            override fun permissions(
                generation: Long,
                requested: Set<String>,
            ) {
                check(permissionGeneration == null)
                permissionGeneration = generation
                var launched = false
                try {
                    permission.launch(requested)
                    launched = true
                } finally {
                    if (!launched) permissionGeneration = null
                }
            }

            override fun schedule(consent: M4Consent) = m4Schedule(this@M4CloudActivity, consent, true)

            override fun cancel() = m4Cancel(this@M4CloudActivity)
        }

    private fun resolve(
        generation: Long,
        result: AuthorizationResult,
    ) {
        if (result.hasResolution()) {
            // Do not replace an outstanding resolution; its callback must retain its generation.
            if (consentGeneration != null) {
                foreground.authorizationFailure(generation, "Previous authorization still open")
            } else {
                consentGeneration = generation
                runCatching {
                    val intent = IntentSenderRequest.Builder(requireNotNull(result.pendingIntent)).build()
                    consent.launch(intent)
                }.onFailure {
                    consentGeneration = null
                    foreground.authorizationFailure(generation, "Unable to open consent")
                }
            }
        } else {
            accept(generation, result)
        }
    }

    private fun accept(
        generation: Long,
        result: AuthorizationResult,
    ) {
        foreground.accept(generation, result.grantedScopes.orEmpty(), result.accessToken)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = BridgeUiPreferences(getSharedPreferences("sbr_ui", MODE_PRIVATE))
        foreground.refresh()
        setContent {
            LaunchedEffect(Unit) {
                while (true) {
                    foreground.refresh()
                    delay(M4_REFRESH_MS)
                }
            }
            BridgeTheme(ui.appearance) {
                M4CloudScreen(foreground, allowMeasurementImports = false) { finish() }
            }
        }
    }

    override fun onDestroy() {
        foreground.close()
        super.onDestroy()
    }
}

@Composable
internal fun M4CloudScreen(
    foreground: M4Foreground,
    allowMeasurementImports: Boolean = true,
    back: () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().padding(8.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Google Health cloud", style = MaterialTheme.typography.titleLarge)
            Text(foreground.message)
            Text(foreground.status, style = MaterialTheme.typography.bodySmall)
            if (!foreground.enabled) {
                Text(
                    "Read-only activity and daily recovery. Sleep authorization is separate.",
                    style = MaterialTheme.typography.bodySmall,
                )
                val connectLabel = if (foreground.connected) "Reconnect" else "Authorize read access"
                M4Button(connectLabel, !foreground.busy, foreground::connect)
                M4Button(
                    if (allowMeasurementImports) "Preview seven days" else "Verify Google Health access",
                    foreground.connected && !foreground.busy,
                    foreground::preview,
                )
                Text(foreground.details, style = MaterialTheme.typography.bodySmall)
                M4Button("Enable summaries only", foreground.ready && !foreground.busy) {
                    foreground.enable(false, false)
                }
                if (allowMeasurementImports) {
                    M4Button("Enable SpO₂ + summaries", foreground.ready && !foreground.busy) {
                        foreground.requestImports(false)
                    }
                    val canEnableEnergy = foreground.ready && foreground.energyReady && !foreground.busy
                    M4Button("Enable SpO₂ + active calories + summaries", canEnableEnergy) {
                        foreground.requestImports(true)
                    }
                } else {
                    Text("Cloud measurements remain read-only until independently qualified.")
                }
            } else {
                M4Button("Sync now", !foreground.busy, foreground.syncNow)
                M4Button("Stop new cloud sync", true, foreground::disconnect)
            }
            Text(
                if (allowMeasurementImports) {
                    "Samsung imports: preview only. No step records written. " +
                        "Active calories require live conversion and explicit consent."
                } else {
                    "After enabling summaries, view activity and recovery in Sable Health. No Health Connect writes."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Text(foreground.history, style = MaterialTheme.typography.bodySmall)
            M4Button("Clear local session", true, foreground::disconnect)
            M4Button("Back", true, back)
        }
    }
}

@Composable
private fun M4Button(
    label: String,
    enabled: Boolean,
    click: () -> Unit,
) {
    TextButton(
        onClick = click,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(label) }
}
