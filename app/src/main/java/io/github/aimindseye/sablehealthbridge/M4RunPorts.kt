package io.github.aimindseye.sablehealthbridge

import android.content.Context
import android.os.SystemClock
import io.github.aimindseye.sablehealthbridge.core.M4ImportPorts
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.M4Window
import io.github.aimindseye.sablehealthbridge.core.M6ActivityRow
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal interface M4RunPorts {
    fun now(): Instant

    fun zone(): ZoneId

    fun elapsed(): Long

    suspend fun account(salt: String): String

    fun batch(
        metric: M4Metric,
        window: M4Window,
        zone: ZoneId,
    ): M4Batch

    fun steps(
        day: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): M4Summary

    fun activity(
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M6ActivityRow> = emptyList()

    fun recovery(
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M7RecoveryRow> = emptyList()

    fun store(
        metric: M4Metric,
        guard: suspend () -> Unit,
    ): M4ImportPorts
}

internal class AndroidM4RunPorts(
    private val context: Context,
    private val state: M4State,
    private val consent: M4Consent,
    private val token: String,
) : M4RunPorts {
    private val api = M4CloudApi(token)

    override fun now(): Instant = Instant.now()

    override fun zone(): ZoneId = ZoneId.systemDefault()

    override fun elapsed(): Long = SystemClock.elapsedRealtime()

    override suspend fun account(salt: String): String = readAccountBinding(token, salt)

    override fun batch(
        metric: M4Metric,
        window: M4Window,
        zone: ZoneId,
    ): M4Batch = api.batch(metric, window, zone)

    override fun steps(
        day: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): M4Summary = api.steps(day, zone, now)

    override fun activity(
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M6ActivityRow> = api.activity(today, zone, now)

    override fun recovery(
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M7RecoveryRow> = api.recovery(today, zone, now)

    override fun store(
        metric: M4Metric,
        guard: suspend () -> Unit,
    ): M4ImportPorts {
        val access = M4HealthAccess(AndroidM4HealthGateway(context), guard)
        return M4HealthStore(context, state, consent, metric, access)
    }
}
