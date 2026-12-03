package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

class M4ImportEngineTest {
    private val binding = "fixture-binding"
    private val start = Instant.parse("2026-01-02T01:00:00Z")
    private val oxygen = M4Observation(M4Metric.OXYGEN, start, start, ZoneOffset.UTC, ZoneOffset.UTC, 96.0)
    private val energy =
        M4Observation(M4Metric.ENERGY, start, start.plusSeconds(60), ZoneOffset.UTC, ZoneOffset.UTC, 1.5)

    private class Ports(
        private val binding: String,
    ) : M4ImportPorts {
        val entries = mutableMapOf<String, M4Entry>()
        val local = mutableListOf<M4Local>()
        var writes = 0
        var reads = 0
        var failWrite = false
        var loseReadback = false
        var failRead = false
        var stopAfterReserve = false
        var stopped = false

        override suspend fun guard() {
            check(!stopped)
        }

        override suspend fun read(points: List<M4Observation>): List<M4Local> {
            reads++
            check(!failRead)
            return if (loseReadback && writes > 0) emptyList() else local.toList()
        }

        override fun journal(key: String): M4Entry? = entries[key]

        override fun reserve(entries: List<M4Entry>) {
            check(entries.all { it.state == M4Journal.RESERVED && this.entries[it.key] == null })
            entries.forEach { this.entries[it.key] = it }
            if (stopAfterReserve) stopped = true
        }

        override fun confirm(entries: List<M4Entry>) {
            entries.forEach {
                check(m4JournalTransition(this.entries[it.key], it))
                this.entries[it.key] = it
            }
        }

        override suspend fun insert(points: List<M4Observation>) {
            check(points.all { entries[it.key(binding)]?.state == M4Journal.RESERVED })
            writes += points.size
            local.addAll(points.map { M4Local(it, it.key(binding)) })
            check(!failWrite)
        }
    }

    private fun <T> run(block: suspend () -> T): T {
        var outcome: Result<T>? = null
        block.startCoroutine(
            object : Continuation<T> {
                override val context = EmptyCoroutineContext

                override fun resumeWith(result: Result<T>) {
                    outcome = result
                }
            },
        )
        return requireNotNull(outcome).getOrThrow()
    }

    @Test fun idempotent() {
        val p = Ports(binding)
        check(run { m4Import(listOf(oxygen), binding, p) }.inserted == 1)
        check(
            p.entries.values
                .single()
                .state == M4Journal.CONFIRMED,
        )
        check(run { m4Import(listOf(oxygen), binding, p) }.existing == 1)
        check(p.writes == 1)
        p.local.clear()
        check(run { m4Import(listOf(oxygen), binding, p) }.held == 1)
        check(p.writes == 1)
    }

    @Test fun uncertaintyAndRecovery() {
        val p = Ports(binding)
        p.failWrite = true
        check(run { m4Import(listOf(oxygen), binding, p) }.uncertain)
        check(
            p.entries.values
                .single()
                .state == M4Journal.RESERVED,
        )
        p.failWrite = false
        check(run { m4Import(listOf(oxygen), binding, p) }.existing == 1)
        check(p.writes == 1)
        val q = Ports(binding)
        q.loseReadback = true
        check(run { m4Import(listOf(oxygen), binding, q) }.uncertain)
        q.local.clear()
        q.loseReadback = false
        check(run { m4Import(listOf(oxygen), binding, q) }.held == 1)
        check(q.writes == 1)
    }

    @Test fun stopsAndIncompleteReads() {
        val p = Ports(binding)
        p.failRead = true
        check(runCatching { run { m4Import(listOf(oxygen), binding, p) } }.isFailure)
        check(p.entries.isEmpty() && p.writes == 0)
        p.failRead = false
        p.stopAfterReserve = true
        check(runCatching { run { m4Import(listOf(oxygen), binding, p) } }.isFailure)
        check(
            p.entries.values
                .single()
                .state == M4Journal.RESERVED &&
                p.writes == 0,
        )
        p.stopped = false
        check(run { m4Import(listOf(oxygen), binding, p) }.held == 1)
        check(p.writes == 0)
    }

    @Test fun conflictsAndEnergyGate() {
        val p = Ports(binding)
        p.local.add(M4Local(oxygen, null, exact = false))
        check(run { m4Import(listOf(oxygen), binding, p) }.held == 1)
        p.local.clear()
        p.local.addAll(listOf(M4Local(oxygen, null), M4Local(oxygen, null)))
        check(run { m4Import(listOf(oxygen), binding, p) }.held == 1)
        p.local.clear()
        check(run { m4Import(listOf(oxygen, oxygen.copy(value = 93.0)), binding, p) }.held == 2)
        check(run { m4Import(listOf(energy), binding, p) }.held == 1)
        check(p.writes == 0)
        check(run { m4Import(listOf(energy), binding, p, energyQualified = true) }.inserted == 1)
        check(run { m4Import(listOf(energy.copy(value = 1.6)), binding, p, energyQualified = true) }.held == 1)
    }

    @Test fun externalMatchesAndJournalTransitions() {
        val p = Ports(binding)
        p.local.add(M4Local(oxygen, null))
        check(run { m4Import(listOf(oxygen), binding, p) }.existing == 1 && p.writes == 0)
        val confirmed = p.entries.values.single()
        check(m4JournalTransition(null, confirmed))
        check(!m4JournalTransition(confirmed, confirmed.copy(state = M4Journal.RESERVED)))
        check(!m4JournalTransition(confirmed, confirmed.copy(fingerprint = "changed")))
        check(!m4JournalTransition(confirmed, confirmed.copy(key = confirmed.key.reversed())))
        check(!m4JournalTransition(null, confirmed.copy(state = M4Journal.ABSENT)))
        check(m4JournalTransition(confirmed, confirmed))
    }

    @Test fun multiBatch() {
        val p = Ports(binding)
        val points = (0L..100L).map { oxygen.copy(start = start.plusSeconds(it), end = start.plusSeconds(it)) }
        check(run { m4Import(points, binding, p) }.inserted == 101)
        check(p.entries.size == 101 && p.reads == 6)
        check(run { m4Import(points, binding, p) }.existing == 101 && p.writes == 101)
    }
}
