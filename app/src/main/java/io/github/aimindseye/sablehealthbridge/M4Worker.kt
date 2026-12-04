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
import io.github.aimindseye.sablehealthbridge.core.m4ScopeAccepted
import io.github.aimindseye.sablehealthbridge.core.m4Scopes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val M4_PERIODIC = "sbr-m4-cloud-periodic-v1"
private const val M4_IMMEDIATE = "sbr-m4-cloud-now-v1"
private const val M4_GENERATION = "generation"
private val m4RunLock = Mutex()
private const val M4_INTERVAL_MINUTES = 30L

internal fun m4Request(): AuthorizationRequest {
    val scopes = m4Scopes.map(::Scope)
    return AuthorizationRequest
        .builder()
        .setRequestedScopes(scopes)
        .setOptOutIncludingGrantedScopes(true)
        .build()
}

internal fun m4Schedule(
    context: Context,
    consent: M4Consent,
    immediate: Boolean,
) {
    val manager = WorkManager.getInstance(context)
    val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val data = workDataOf(M4_GENERATION to consent.generation)
    val periodic =
        PeriodicWorkRequestBuilder<M4Worker>(M4_INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setInputData(data)
            .build()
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

private suspend fun m4Silent(context: Context): String? =
    suspendCancellableCoroutine { continuation ->
        Identity
            .getAuthorizationClient(context)
            .authorize(m4Request())
            .addOnSuccessListener { grant ->
                val token = grant.accessToken
                val result =
                    token.takeIf {
                        !grant.hasResolution() && m4ScopeAccepted(grant.grantedScopes.orEmpty(), it)
                    }
                if (continuation.isActive) continuation.resume(result)
            }.addOnFailureListener {
                if (continuation.isActive) continuation.resume(null)
            }.addOnCanceledListener {
                if (continuation.isActive) continuation.resume(null)
            }
    }

internal class M4Pause(
    val status: M4Status,
) : Exception()

class M4Worker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            m4RunLock.withLock {
                val state = M4State(applicationContext)
                val consent = state.current() ?: return@withLock Result.success()
                if (inputData.getString(M4_GENERATION) != consent.generation) return@withLock Result.success()
                if (consent.oxygen || consent.energy) {
                    state.report(consent, M4Report(M4Status.INCOMPLETE, Instant.now().toEpochMilli(), 0, 0, 0, 0, 0))
                    return@withLock Result.success()
                }
                m4RunWorker(state, consent, { m4Silent(applicationContext) }) { token, progress ->
                    val ports = AndroidM4RunPorts(applicationContext, state, consent, token)
                    M4RunSession(state, consent, ports).execute(progress)
                }
                // No retry of a partially submitted write. Reservations hold on the next scheduled run.
                Result.success()
            }
        }
}

internal suspend fun m4RunWorker(
    state: M4State,
    consent: M4Consent,
    authorize: suspend () -> String?,
    execute: suspend (String, (M4Report) -> Unit) -> M4Report,
) {
    var report = M4Report(M4Status.RUNNING, 0, 0, 0, 0, 0, 0)
    state.report(consent, report)
    try {
        val token = authorize() ?: throw M4Pause(M4Status.AUTH_REQUIRED)
        report = execute(token) { updated -> report = updated }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (pause: M4Pause) {
        report = report.copy(status = pause.status)
    } catch (_: SecurityException) {
        report = report.copy(status = M4Status.PERMISSION_REQUIRED)
    } catch (failure: Hold) {
        report = report.copy(status = m4FailureStatus(failure.label))
    } catch (_: Exception) {
        report = report.copy(status = M4Status.INCOMPLETE)
    }
    state.report(consent, report.copy(finished = Instant.now().toEpochMilli()))
}

internal fun m4FailureStatus(label: String): M4Status =
    if (label.contains("API HTTP 401") || label.contains("API HTTP 403")) {
        M4Status.AUTH_REQUIRED
    } else {
        M4Status.INCOMPLETE
    }
