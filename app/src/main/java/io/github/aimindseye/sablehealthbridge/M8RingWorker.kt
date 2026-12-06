package io.github.aimindseye.sablehealthbridge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.aimindseye.sablehealthbridge.core.M8RingDecision
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.m8RingDay
import io.github.aimindseye.sablehealthbridge.core.m8RingDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

internal const val M8_RING_WORK = "sbr-m8-ring-periodic-v1"
private const val M8_INTERVAL_MINUTES = 60L
private const val M8_SCHEDULE_TIMEOUT_SECONDS = 30L
internal val m8RingReadLock = Mutex()
internal val M8_RING_PERMISSIONS = RING_HISTORY_PERMISSIONS + HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

internal suspend fun m8ScheduleRing(
    context: Context,
    consent: M8RingConsent,
) = withContext(Dispatchers.IO) {
    val work =
        PeriodicWorkRequestBuilder<M8RingWorker>(M8_INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setInitialDelay(M8_INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setInputData(workDataOf("generation" to consent.generation))
            .build()
    WorkManager
        .getInstance(context)
        .enqueueUniquePeriodicWork(M8_RING_WORK, ExistingPeriodicWorkPolicy.UPDATE, work)
        .result
        .get(M8_SCHEDULE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    Unit
}

internal fun m8StopRing(context: Context) {
    M8RingState(context).stop()
    WorkManager.getInstance(context).cancelUniqueWork(M8_RING_WORK)
}

/** Production adapter boundary; the same guarded engine is exercised with deterministic test ports. */
internal interface M8RingPorts {
    suspend fun guard(): RegisteredRing

    suspend fun read(
        registration: RegisteredRing,
        day: RingDay,
        now: Instant,
    ): RingReadResult

    fun store(): RingHistoryStore
}

/** No network, interactive permission requests, setting writes or blind retry of a submission. */
class M8RingWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        m8RingReadLock.withLock {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val state = M8RingState(applicationContext)
                executeM8RingWork(state, inputData.getString("generation")) { current, consent ->
                    AndroidM8RingPorts(applicationContext, current, consent)
                }
            }
            Result.success()
        }
}

internal suspend fun executeM8RingWork(
    state: M8RingState,
    generation: String?,
    ports: (M8RingState, M8RingConsent) -> M8RingPorts,
) {
    val consent = state.current() ?: return
    if (generation != consent.generation) return
    val day = state.cursor()
    val status =
        try {
            m8RunRing(state, consent, day, ports(state, consent))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "Held: connection, permission or import not confirmed"
        }
    state.report(consent, status, day)
}

internal suspend fun m8RunRing(
    state: M8RingState,
    consent: M8RingConsent,
    daysAgo: Int,
    ports: M8RingPorts,
    clock: () -> Instant = Instant::now,
): String {
    val registration = ports.guard()
    val now = clock()
    val day = m8RingDay(now, ZoneId.of(consent.zone), daysAgo)
    val dayId = "day_${day.start.epochSecond}"
    val held =
        when {
            consent.cutover?.allows(day.start, day.zone) == false -> "Held: before prospective cutover"
            m8RingDecision(day, now, state.attempted(dayId)) != M8RingDecision.READ ->
                "Held: previously attempted or ineligible day"
            else -> null
        }
    if (held != null) return held
    val result = ports.read(registration, day, now)
    check(result.day.day == day)
    return when {
        !result.stepsComplete || !result.pulseComplete -> "Held: incomplete ring history"
        result.day.count() == 0 -> "No eligible steps or pulse; no records written"
        else -> m8ImportCompleteDay(state, consent, result, ports, clock)
    }
}

private suspend fun m8ImportCompleteDay(
    state: M8RingState,
    consent: M8RingConsent,
    result: RingReadResult,
    ports: M8RingPorts,
    clock: () -> Instant,
): String {
    val day = result.day.day
    val dayId = "day_${day.start.epochSecond}"
    val store = ports.store()
    if (store.conflicts(day, ringRecords(result.day, consent.registration))) {
        return "Held: existing Health Connect records"
    }
    val count =
        importRingDay(store, result.day, consent.registration, RingImportApproval(true, clock())) {
            ports.guard()
            state.reserve(consent, dayId)
            ports.guard()
        }
    state.confirm(dayId)
    return "Completed day: $count records verified"
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@SuppressLint("MissingPermission") // Permission and adapter checks; platform revocation fails closed.
private class AndroidM8RingPorts(
    private val context: Context,
    private val state: M8RingState,
    private val consent: M8RingConsent,
) : M8RingPorts {
    override suspend fun guard(): RegisteredRing = m8RingGuard(context, state, consent)

    override suspend fun read(
        registration: RegisteredRing,
        day: RingDay,
        now: Instant,
    ): RingReadResult {
        val adapter = checkNotNull(context.getSystemService(BluetoothManager::class.java)?.adapter)
        check(adapter.isEnabled)
        return readRingHistory(AndroidRingPort(context, adapter.getRemoteDevice(registration.address)), day, now)
    }

    override fun store(): RingHistoryStore = AndroidRingHistoryStore(context, consent.cutover)
}

internal suspend fun m8RingGuard(
    context: Context,
    state: M8RingState,
    consent: M8RingConsent,
): RegisteredRing {
    currentCoroutineContext().ensureActive()
    check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && state.current() == consent)
    check(!consent.local || ZoneId.systemDefault().id == consent.zone)
    check(context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)
    check(backgroundReadAvailable(context))
    val permissions = HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()
    check(permissions.containsAll(M8_RING_PERMISSIONS) && state.current() == consent)
    val registration = checkNotNull(RingRegistry(context).get())
    check(registration.id == consent.registration)
    return registration
}
