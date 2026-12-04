package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.m4Import
import io.github.aimindseye.sablehealthbridge.core.m4Window

private const val RECENT_DAYS = 7L
private const val LAST_SUMMARY_DAY = 6L
private const val ACCOUNT_CHECK_MS = 120000L

internal class M4RunSession(
    private val state: M4State,
    private val consent: M4Consent,
    private val ports: M4RunPorts,
) {
    private var checkedAt = -1L

    private suspend fun checkAccount() {
        if (!state.isCurrent(consent)) throw M4Pause(M4Status.OFF)
        val elapsed = ports.elapsed()
        if (checkedAt < 0 || elapsed - checkedAt >= ACCOUNT_CHECK_MS) {
            if (ports.account(consent.salt) != consent.binding) throw M4Pause(M4Status.ACCOUNT_CHANGED)
            checkedAt = elapsed
        }
    }

    suspend fun execute(progress: (M4Report) -> Unit): M4Report {
        checkAccount()
        val now = ports.now()
        val zone = ports.zone()
        val window = m4Window(now, zone, RECENT_DAYS)
        val empty = M4Batch(emptyList(), 0, 0, 0)
        val oxygen = if (consent.oxygen) ports.batch(M4Metric.OXYGEN, window, zone) else empty
        val energy = if (consent.energy) ports.batch(M4Metric.ENERGY, window, zone) else empty
        val today = now.atZone(zone).toLocalDate()
        val summaries = (0L..LAST_SUMMARY_DAY).map { ports.steps(today.minusDays(it), zone, ports.now()) }
        checkAccount()
        var report =
            M4Report(
                M4Status.RUNNING,
                0,
                0,
                0,
                oxygen.held + energy.held,
                oxygen.samsung + energy.samsung,
                oxygen.other + energy.other,
            )
        progress(report)
        if (oxygen.invalid > 0 || energy.invalid > 0) throw M4Pause(M4Status.INCOMPLETE)
        report = importMetric(M4Metric.OXYGEN, oxygen, consent.oxygen, report, progress)
        report = importMetric(M4Metric.ENERGY, energy, consent.energy, report, progress)
        val summaryOnly = !consent.oxygen && !consent.energy
        val activity = if (summaryOnly) ports.activity(today, zone, ports.now()) else emptyList()
        checkAccount()
        val recovery = if (summaryOnly) ports.recovery(today, zone, ports.now()) else emptyList()
        checkedAt = -1L
        checkAccount()
        state.cacheStore.save(consent, summaries, activity, recovery)
        return report.copy(status = M4Status.COMPLETE)
    }

    private suspend fun importMetric(
        metric: M4Metric,
        batch: M4Batch,
        enabled: Boolean,
        report: M4Report,
        progress: (M4Report) -> Unit,
    ): M4Report {
        if (!enabled || batch.records.isEmpty()) return report.copy(held = report.held + batch.records.size)
        val energy = metric == M4Metric.ENERGY
        if (energy && !m4EnergyRoundTrip(batch.records, consent.binding)) throw M4Pause(M4Status.INCOMPLETE)
        val store = ports.store(metric, ::checkAccount)
        val imported = m4Import(batch.records, consent.binding, store, energyQualified = energy)
        val updated =
            report.copy(
                inserted = report.inserted + imported.inserted,
                existing = report.existing + imported.existing,
                held = report.held + imported.held,
            )
        progress(updated)
        if (imported.uncertain) throw M4Pause(M4Status.UNCERTAIN)
        return updated
    }
}
