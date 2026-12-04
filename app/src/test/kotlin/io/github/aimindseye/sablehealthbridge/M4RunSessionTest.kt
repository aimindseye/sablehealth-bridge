package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M4Entry
import io.github.aimindseye.sablehealthbridge.core.M4ImportPorts
import io.github.aimindseye.sablehealthbridge.core.M4Local
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Observation
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.M4Window
import io.github.aimindseye.sablehealthbridge.core.M6ActivityRow
import io.github.aimindseye.sablehealthbridge.core.M6Metric
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryMetric
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryRow
import io.github.aimindseye.sablehealthbridge.core.key
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4RunSessionTest {
    private val state = M4State(RuntimeEnvironment.getApplication())
    private val ports = Ports()

    @Before
    fun initializeAccountSalt() {
        state.salt()
    }

    @Test
    fun summariesOnlyNeverOpensImportStore() =
        runBlocking {
            val consent = state.enable(ports.binding, false, false)
            val result = M4RunSession(state, consent, ports).execute {}
            check(result.status == M4Status.COMPLETE && result.held == 0)
            check(ports.stores == 0 && state.cacheStore.cached().size == 7)
            check(ports.queried.isEmpty() && ports.activityCalls == 1 && ports.recoveryCalls == 1)
            state.report(consent, result.copy(finished = ports.now().toEpochMilli()))
            val activity = state.cacheStore.activity().single()
            check(activity.value == 1.25)
            val recovery = state.cacheStore.recovery().single()
            check(recovery.metric == M7RecoveryMetric.HRV)
        }

    @Test
    fun twoMetricsImportAndReadback() =
        runBlocking {
            val consent = state.enable(ports.binding, true, true)
            val result = M4RunSession(state, consent, ports).execute {}
            check(result.status == M4Status.COMPLETE && result.inserted == 2)
            check(ports.stores == 2 && ports.local.size == 2 && ports.activityCalls == 0)
            check(ports.recoveryCalls == 0)
            check(ports.queried == listOf(M4Metric.OXYGEN, M4Metric.ENERGY))
        }

    @Test
    fun invalidBatchAndChangedAccountPreventWrites() =
        runBlocking {
            val consent = state.enable(ports.binding, true, true)
            ports.invalid = true
            val invalid = runCatching { M4RunSession(state, consent, ports).execute {} }
            check((invalid.exceptionOrNull() as M4Pause).status == M4Status.INCOMPLETE)
            check(ports.stores == 0 && state.cacheStore.cached().isEmpty())
            ports.binding = "b".repeat(64)
            val changed = runCatching { M4RunSession(state, consent, ports).execute {} }
            check((changed.exceptionOrNull() as M4Pause).status == M4Status.ACCOUNT_CHANGED)
            state.stop()
            val stopped = runCatching { M4RunSession(state, consent, ports).execute {} }
            check((stopped.exceptionOrNull() as M4Pause).status == M4Status.OFF)
        }

    @Test
    fun uncertainReadbackDoesNotPublishCache() =
        runBlocking {
            val consent = state.enable(ports.binding, true, false)
            ports.persist = false
            val result = runCatching { M4RunSession(state, consent, ports).execute {} }
            check((result.exceptionOrNull() as M4Pause).status == M4Status.UNCERTAIN)
            check(state.cacheStore.cached().isEmpty() && ports.stores == 1)
            check(ports.queried == listOf(M4Metric.OXYGEN))
        }

    private class Ports : M4RunPorts {
        var binding = "a".repeat(64)
        var invalid = false
        var persist = true
        var stores = 0
        var activityCalls = 0
        var recoveryCalls = 0
        val queried = mutableListOf<M4Metric>()
        private val time = Instant.parse("2026-01-02T01:00:00Z")
        val local = mutableListOf<M4Local>()
        private val journal = mutableMapOf<String, M4Entry>()

        override fun now(): Instant = time

        override fun zone(): ZoneId = ZoneOffset.UTC

        override fun elapsed(): Long = 0L

        override suspend fun account(salt: String): String = binding

        override fun batch(
            metric: M4Metric,
            window: M4Window,
            zone: ZoneId,
        ): M4Batch {
            queried.add(metric)
            check(
                window ==
                    io.github.aimindseye.sablehealthbridge.core
                        .m4Window(time, zone, 7),
            )
            val start = time.minusSeconds(120)
            val end = if (metric == M4Metric.OXYGEN) start else time.minusSeconds(60)
            val value = if (metric == M4Metric.OXYGEN) 96.0 else 1.5
            val point = M4Observation(metric, start, end, ZoneOffset.UTC, ZoneOffset.UTC, value)
            return M4Batch(listOf(point), 0, 0, 0, if (invalid) 1 else 0)
        }

        override fun steps(
            day: LocalDate,
            zone: ZoneId,
            now: Instant,
        ) = M4Summary(day, zone.id, 42L, now)

        override fun activity(
            today: LocalDate,
            zone: ZoneId,
            now: Instant,
        ): List<M6ActivityRow> {
            activityCalls++
            return listOf(M6ActivityRow(M6Metric.DISTANCE, today, zone.id, 1.25, now))
        }

        override fun recovery(
            today: LocalDate,
            zone: ZoneId,
            now: Instant,
        ): List<M7RecoveryRow> {
            recoveryCalls++
            return listOf(M7RecoveryRow(M7RecoveryMetric.HRV, today, zone.id, 42.5, now))
        }

        override fun store(
            metric: M4Metric,
            guard: suspend () -> Unit,
        ): M4ImportPorts {
            val checkAccount = guard
            stores++
            return object : M4ImportPorts {
                override suspend fun guard() = checkAccount()

                override suspend fun read(points: List<M4Observation>): List<M4Local> {
                    val records = local.filter { it.observation.metric == metric }
                    return records
                }

                override fun journal(key: String) = journal[key]

                override fun reserve(entries: List<M4Entry>) {
                    entries.forEach { journal[it.key] = it }
                }

                override fun confirm(entries: List<M4Entry>) = reserve(entries)

                override suspend fun insert(points: List<M4Observation>) {
                    if (persist) local.addAll(points.map { M4Local(it, it.key(binding), true) })
                }
            }
        }
    }
}
