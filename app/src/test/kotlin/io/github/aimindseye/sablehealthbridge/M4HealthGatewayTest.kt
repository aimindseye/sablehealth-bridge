package io.github.aimindseye.sablehealthbridge

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest
import io.github.aimindseye.sablehealthbridge.core.M4Journal
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Observation
import io.github.aimindseye.sablehealthbridge.core.entry
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4HealthGatewayTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val state = M4State(ctx)
    private val binding = "a".repeat(64)
    private val time = Instant.parse("2026-01-02T01:00:00Z")
    private val oxygen = M4Observation(M4Metric.OXYGEN, time, time, ZoneOffset.UTC, ZoneOffset.UTC, 96.0)
    private val energy = oxygen.copy(metric = M4Metric.ENERGY, end = time.plusSeconds(60), value = 1.5)
    private val gateway = Gateway()

    private fun store(
        consent: M4Consent,
        metric: M4Metric,
    ): M4HealthStore = M4HealthStore(ctx, state, consent, metric, M4HealthAccess(gateway) {})

    @Before
    fun initializeAccountSalt() {
        state.salt()
    }

    @Test
    fun oxygenPagesConversionAndJournal() =
        runBlocking {
            val consent = state.enable(binding, true, false)
            val store = store(consent, M4Metric.OXYGEN)
            gateway.oxygen = listOf(m4HealthRecord(oxygen, binding) as OxygenSaturationRecord)
            gateway.pages = listOf("next", null).iterator()
            store.guard()
            val local = store.read(listOf(oxygen))
            check(local.size == 2 && local.all { it.observation == oxygen && it.exact })
            val entry = oxygen.entry(binding, M4Journal.RESERVED)
            store.reserve(listOf(entry))
            check(store.journal(entry.key) == entry)
            store.insert(listOf(oxygen))
            check(gateway.written.single() is OxygenSaturationRecord)
            val confirmed = entry.copy(state = M4Journal.CONFIRMED)
            store.confirm(listOf(confirmed))
            check(store.journal(entry.key) == confirmed)
        }

    @Test
    fun energyAndPermissionRecheck() =
        runBlocking {
            val consent = state.enable(binding, true, true)
            val store = store(consent, M4Metric.ENERGY)
            gateway.energy = listOf(m4HealthRecord(energy, binding) as ActiveCaloriesBurnedRecord)
            check(store.read(listOf(energy)).single().observation == energy)
            store.insert(listOf(energy))
            check(gateway.written.single() is ActiveCaloriesBurnedRecord)
            gateway.grants = emptySet()
            check(runCatching { store.insert(listOf(energy)) }.exceptionOrNull() is SecurityException)
            check(gateway.written.size == 1)
            state.stop()
            check(runCatching { store.guard() }.isFailure)
        }

    @Test
    fun repeatedOrInvalidCursorAndWrongMetricFailClosed() =
        runBlocking {
            val consent = state.enable(binding, true, false)
            val store = store(consent, M4Metric.OXYGEN)
            for (tokens in listOf(listOf("repeat", "repeat"), listOf(""), listOf("a".repeat(8193)))) {
                gateway.pages = tokens.iterator()
                check(runCatching { store.read(listOf(oxygen)) }.isFailure)
            }
            check(runCatching { store.read(emptyList()) }.isFailure)
            check(runCatching { store.read(listOf(energy)) }.isFailure)
            check(runCatching { store(consent, M4Metric.ENERGY).guard() }.isFailure)
            check(gateway.written.isEmpty())
        }

    private class Gateway : M4HealthGateway {
        var grants = m4OxygenPermissions + m4EnergyPermissions
        var oxygen = emptyList<OxygenSaturationRecord>()
        var energy = emptyList<ActiveCaloriesBurnedRecord>()
        var pages: Iterator<String?> = emptyList<String?>().iterator()
        val written = mutableListOf<Record>()

        override suspend fun permissions(): Set<String> = grants

        override suspend fun oxygen(request: ReadRecordsRequest<OxygenSaturationRecord>) =
            oxygen to if (pages.hasNext()) pages.next() else null

        override suspend fun energy(request: ReadRecordsRequest<ActiveCaloriesBurnedRecord>) =
            energy to if (pages.hasNext()) pages.next() else null

        override suspend fun insert(records: List<Record>) {
            written.addAll(records)
        }
    }
}
