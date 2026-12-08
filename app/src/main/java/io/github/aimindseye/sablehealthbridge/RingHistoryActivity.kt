package io.github.aimindseye.sablehealthbridge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.assessRingRepeat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** Foreground only; never starts Bluetooth or writes Health Connect on launch. */
class RingHistoryActivity : ComponentActivity() {
    private val registry by lazy { RingRegistry(this) }
    private var registration by mutableStateOf<RegisteredRing?>(null)
    private var result by mutableStateOf<RingReadResult?>(null)
    private var status by mutableStateOf("Ready")
    private var busy by mutableStateOf(false)
    private var job: Job? = null
    internal var historyReader: suspend (RingReadPort, RingDay, Instant) -> RingReadResult = ::readRingHistoryWithParity
    internal var historyStore: () -> RingHistoryStore = { AndroidRingHistoryStore(this) }
    private val permissions =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
            status =
                if (granted.containsAll(RING_HISTORY_PERMISSIONS)) {
                    "Import access granted"
                } else {
                    "Import access incomplete"
                }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        registration = registry.get()
        val prefs = BridgeUiPreferences(getSharedPreferences("sbr_ui", MODE_PRIVATE))
        setContent {
            BridgeTheme(prefs.appearance) {
                Surface(Modifier.fillMaxSize()) {
                    RingHistoryPanel(
                        registration != null,
                        busy,
                        status,
                        result,
                        RingHistoryActions(
                            onRead = ::read,
                            onSelectionChanged = ::invalidatePreview,
                            onGrant = {
                                runCatching { permissions.launch(RING_HISTORY_PERMISSIONS) }
                                    .onFailure { status = "Health Connect access unavailable" }
                            },
                            onImport = ::applyHistory,
                            onForget = ::forgetRing,
                            onBack = ::finish,
                            autoControls = {
                                M8RingControls(registration, result, busy) {
                                    runCatching {
                                        check(backgroundReadAvailable(this@RingHistoryActivity))
                                        permissions.launch(M8_RING_PERMISSIONS)
                                    }.onFailure { status = "Background ring access unavailable" }
                                }
                            },
                        ),
                    )
                }
            }
        }
    }

    private fun forgetRing() {
        runCatching {
            if (M8RingState(this).current() != null) m8StopRing(this)
            registry.forget()
            registration = null
            result = null
        }.onFailure { status = "Unable to confirm ring sync stopped; registration retained" }
    }

    private fun invalidatePreview() {
        result = null
        status = "Selection changed; read the selected day again"
    }

    @SuppressLint("MissingPermission") // Explicit guards; platform errors are handled by runOperation.
    private fun read(
        daysAgo: Int,
        localClock: Boolean,
    ) {
        if (busy || registration == null) return
        val automatic = M8RingState(this).current() != null
        if (automatic || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            status =
                if (automatic) {
                    "Stop automatic ring sync before manual review"
                } else {
                    "Native history requires Android 13 or newer"
                }
            return
        }
        val selected = checkNotNull(registration)
        val prior = result
        result = null
        runOperation("Reading ring history…") {
            check(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)
            val adapter = checkNotNull(getSystemService(BluetoothManager::class.java)?.adapter)
            check(adapter.isEnabled)
            val zone = if (localClock) ZoneId.systemDefault() else ZoneOffset.UTC
            val now = Instant.now()
            val day = RingDay(now.atZone(zone).toLocalDate().minusDays(daysAgo.toLong()), zone)
            val port = AndroidRingPort(this, adapter.getRemoteDevice(selected.address))
            val preview = m8RingReadLock.withLock { historyReader(port, day, now) }
            status = "Reading Health Connect comparison…"
            val bothComplete =
                prior?.stepsComplete == true && prior.pulseComplete && preview.stepsComplete && preview.pulseComplete
            result =
                preview.copy(
                    audit = auditPreview(preview, selected.id),
                    readId = UUID.randomUUID().toString(),
                    repeatAssessment = assessRingRepeat(prior?.day, preview.day, bothComplete),
                    importAttempted =
                        M8RingState(this@RingHistoryActivity).attempted("day_${day.start.epochSecond}"),
                )
            status = "History preview ready; nothing imported"
        }
    }

    private suspend fun auditPreview(
        preview: RingReadResult,
        registration: String,
    ): M8RingAudit {
        if (!preview.stepsComplete || !preview.pulseComplete) {
            return unavailableRingAudit(M8AuditStatus.NATIVE_PREVIEW_INCOMPLETE)
        }
        return try {
            readM8RingAudit(
                { HealthConnectClient.getOrCreate(this) },
                preview.day.day,
                ringRecords(preview.day, registration),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            unavailableRingAudit(M8AuditStatus.PREPARATION_FAILED)
        }
    }

    private fun applyHistory(confirmed: Boolean) {
        val selected = registration
        val snapshot = result?.takeIf { it.stepsComplete && it.pulseComplete }
        if (selected == null || snapshot == null) return
        val preview = snapshot.day
        val state = M8RingState(this)
        if (state.current() != null) {
            status = "Stop automatic ring sync before manual import"
            return
        }
        val dayId = "day_${preview.day.start.epochSecond}"
        runOperation("Checking Health Connect before import…") {
            check(registry.get() == selected)
            check(!state.attempted(dayId))
            val count =
                importRingDay(historyStore(), preview, selected.id, RingImportApproval(confirmed, Instant.now())) {
                    check(registry.get() == selected)
                    state.reserveManual(dayId)
                }
            state.confirm(dayId)
            result = null
            status = "$count records imported; metadata and independent readback verified."
        }
    }

    private fun runOperation(
        label: String,
        work: suspend () -> Unit,
    ) {
        if (busy) return
        busy = true
        status = label
        job =
            lifecycleScope.launch {
                try {
                    work()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    result = null
                    status = "Not confirmed. Review connection, permissions and existing records before retrying."
                } finally {
                    busy = false
                }
            }
    }

    override fun onStop() {
        if (busy) status = "Operation stopped; review Health Connect before repeating"
        job?.cancel()
        result = null
        super.onStop()
    }
}
