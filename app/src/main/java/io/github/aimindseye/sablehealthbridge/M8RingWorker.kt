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
import io.github.aimindseye.sablehealthbridge.core.m8RingDay
import io.github.aimindseye.sablehealthbridge.core.m8RingDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

private const val M8_RING_WORK = "sbr-m8-ring-periodic-v1"
private const val M8_INTERVAL_MINUTES = 60L
private const val M8_SCHEDULE_TIMEOUT_SECONDS = 30L
internal val m8RingReadLock = Mutex()
internal val M8_RING_PERMISSIONS = RING_HISTORY_PERMISSIONS + HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

internal suspend fun m8ScheduleRing(context: Context, consent: M8RingConsent) = withContext(Dispatchers.IO) {
    val work = PeriodicWorkRequestBuilder<M8RingWorker>(M8_INTERVAL_MINUTES, TimeUnit.MINUTES)
        .setInputData(workDataOf("generation" to consent.generation)).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(M8_RING_WORK, ExistingPeriodicWorkPolicy.UPDATE, work)
        .result.get(M8_SCHEDULE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    Unit
}

internal fun m8StopRing(context: Context) {
    M8RingState(context).stop()
    WorkManager.getInstance(context).cancelUniqueWork(M8_RING_WORK)
}

/** No network, interactive permission requests, ring setting writes or automatic retry of a submission. */
class M8RingWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = m8RingReadLock.withLock {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@withLock Result.success()
        val state = M8RingState(applicationContext)
        val consent = state.current() ?: return@withLock Result.success()
        if (inputData.getString("generation") != consent.generation) return@withLock Result.success()
        val day = state.cursor()
        val status = try {
            m8RunRing(applicationContext, state, consent, day)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "Held: connection, permission or import not confirmed"
        }
        state.report(consent, status, day)
        Result.success()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@SuppressLint("MissingPermission") // Permission and adapter checks; platform revocation fails closed.
private suspend fun m8RunRing(
    context: Context,
    state: M8RingState,
    consent: M8RingConsent,
    daysAgo: Int,
): String {
    val registration = m8RingGuard(context, state, consent)
    val now = Instant.now()
    val day = m8RingDay(now, ZoneId.of(consent.zone), daysAgo)
    val key = "day_${day.start.epochSecond}"
    if (m8RingDecision(day, now, state.attempted(key)) != M8RingDecision.READ) return "Held: previously attempted or ineligible day"
    val adapter = checkNotNull(context.getSystemService(BluetoothManager::class.java)?.adapter)
    check(adapter.isEnabled)
    val result = readRingHistory(AndroidRingPort(context, adapter.getRemoteDevice(registration.address)), day, now)
    if (!result.stepsComplete || !result.pulseComplete) return "Held: incomplete ring history"
    if (result.day.count() == 0) return "No eligible steps or pulse; no records written"
    val store = AndroidRingHistoryStore(context)
    if (store.overlaps(day)) return "Held: existing Health Connect records"
    val count = importRingDay(store, result.day, registration.id, true, Instant.now()) {
        m8RingGuard(context, state, consent)
        state.reserve(consent, key)
        m8RingGuard(context, state, consent)
    }
    state.confirm(key)
    return "Completed day: $count records verified"
}

private suspend fun m8RingGuard(context: Context, state: M8RingState, consent: M8RingConsent): RegisteredRing {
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
