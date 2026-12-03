package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.m4Import
import io.github.aimindseye.sablehealthbridge.core.m4ScopeAccepted
import io.github.aimindseye.sablehealthbridge.core.m4Scopes
import io.github.aimindseye.sablehealthbridge.core.m4Window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val M4_PERIODIC = "sbr-m4-cloud-periodic-v1"
private const val M4_IMMEDIATE = "sbr-m4-cloud-now-v1"
private const val M4_GENERATION = "generation"
private val m4RunLock = Mutex()
private const val M4_INTERVAL_MINUTES = 30L
private const val M4_INITIAL_DAYS = 14L
private const val M4_RECENT_DAYS = 7L

internal fun m4Request(): AuthorizationRequest = AuthorizationRequest.builder().setRequestedScopes(m4Scopes.map(::Scope)).build()

internal fun m4Schedule(context: Context, consent: M4Consent, immediate: Boolean) {
    val manager = WorkManager.getInstance(context)
    val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val data = workDataOf(M4_GENERATION to consent.generation)
    val periodic = PeriodicWorkRequestBuilder<M4Worker>(M4_INTERVAL_MINUTES, TimeUnit.MINUTES)
        .setConstraints(constraints).setInputData(data).build()
    manager.enqueueUniquePeriodicWork(M4_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, periodic)
    if (immediate) {
        val now = OneTimeWorkRequestBuilder<M4Worker>().setConstraints(constraints).setInputData(data).build()
        manager.enqueueUniqueWork(M4_IMMEDIATE, ExistingWorkPolicy.KEEP, now)
    }
}

internal fun m4Cancel(context: Context) {
    val manager = WorkManager.getInstance(context)
    manager.cancelUniqueWork(M4_PERIODIC)
    manager.cancelUniqueWork(M4_IMMEDIATE)
}

private suspend fun m4Silent(context: Context): String? = suspendCancellableCoroutine { continuation ->
    Identity.getAuthorizationClient(context).authorize(m4Request()).addOnSuccessListener { grant ->
        val token = grant.accessToken
        val result = token.takeIf { !grant.hasResolution() && m4ScopeAccepted(grant.grantedScopes.orEmpty(), it) }
        if (continuation.isActive) continuation.resume(result)
    }.addOnFailureListener {
        if (continuation.isActive) continuation.resume(null)
    }.addOnCanceledListener {
        if (continuation.isActive) continuation.resume(null)
    }
}

private class M4Pause(val status: M4Status) : Exception()

class M4Worker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        m4RunLock.withLock {
            val state = M4State(applicationContext)
            val consent = state.current() ?: return@withLock Result.success()
            if (inputData.getString(M4_GENERATION) != consent.generation) return@withLock Result.success()
            var report = M4Report(M4Status.RUNNING, 0, 0, 0, 0, 0, 0)
            state.report(consent, report)
            try {
                val token = m4Silent(applicationContext) ?: throw M4Pause(M4Status.AUTH_REQUIRED)
                var checkedAt = -1L
                val checkAccount: suspend () -> Unit = {
                    if (!state.isCurrent(consent)) throw M4Pause(M4Status.OFF)
                    val elapsed = android.os.SystemClock.elapsedRealtime()
                    // One immutable account-bound access token per run; reverify periodically, and check consent every time.
                    if (checkedAt < 0 || elapsed - checkedAt >= 120000L) {
                        if (readAccountBinding(token, consent.salt) != consent.binding) throw M4Pause(M4Status.ACCOUNT_CHANGED)
                        checkedAt = elapsed
                    }
                }
                checkAccount()
                val now = Instant.now()
                val zone = ZoneId.systemDefault()
                val window = m4Window(now, zone, if (consent.initial) M4_INITIAL_DAYS else M4_RECENT_DAYS)
                val api = M4CloudApi(token)
                val oxygen = api.batch(M4Metric.OXYGEN, window, zone)
                val energy = api.batch(M4Metric.ENERGY, window, zone)
                val today = now.atZone(zone).toLocalDate()
                val summaries = (0L..6L).map { api.steps(today.minusDays(it), zone, Instant.now()) }
                checkAccount()
                report = report.copy(held = oxygen.held + energy.held,
                    samsung = oxygen.samsung + energy.samsung, other = oxygen.other + energy.other)
                if (oxygen.invalid > 0 || energy.invalid > 0) throw M4Pause(M4Status.INCOMPLETE)
                // Each metric requires separate affirmative consent and a complete live query.
                if (consent.oxygen) {
                    val store = M4HealthStore(applicationContext, state, consent, M4Metric.OXYGEN, checkAccount)
                    val imported = m4Import(oxygen.records, consent.binding, store)
                    report = report.copy(inserted = imported.inserted, existing = imported.existing, held = report.held + imported.held)
                    if (imported.uncertain) throw M4Pause(M4Status.UNCERTAIN)
                } else report = report.copy(held = report.held + oxygen.records.size)
                if (consent.energy && energy.records.isNotEmpty()) {
                    if (!m4EnergyRoundTrip(energy.records, consent.binding)) {
                        throw M4Pause(M4Status.INCOMPLETE)
                    }
                    val store = M4HealthStore(applicationContext, state, consent, M4Metric.ENERGY, checkAccount)
                    val imported = m4Import(energy.records, consent.binding, store, energyQualified = true)
                    report = report.copy(inserted = report.inserted + imported.inserted, existing = report.existing + imported.existing,
                        held = report.held + imported.held)
                    if (imported.uncertain) throw M4Pause(M4Status.UNCERTAIN)
                } else report = report.copy(held = report.held + energy.records.size)
                checkAccount()
                state.save(consent, summaries)
                report = report.copy(status = M4Status.COMPLETE)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (pause: M4Pause) {
                report = report.copy(status = pause.status)
            } catch (_: SecurityException) {
                report = report.copy(status = M4Status.PERMISSION_REQUIRED)
            } catch (failure: Hold) {
                val status = if (failure.label.contains("API HTTP 401") || failure.label.contains("API HTTP 403"))
                    M4Status.AUTH_REQUIRED else M4Status.INCOMPLETE
                report = report.copy(status = status)
            } catch (_: Exception) {
                report = report.copy(status = M4Status.INCOMPLETE)
            }
            state.report(consent, report.copy(finished = Instant.now().toEpochMilli()))
            // No automatic retry of a partially submitted write. Durable reservations hold on the next scheduled run.
            Result.success()
        }
    }
}
