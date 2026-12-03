package io.github.aimindseye.sablehealthbridge

import android.content.Context
import android.os.SystemClock
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.m4Import
import io.github.aimindseye.sablehealthbridge.core.m4Window
import java.time.Instant
import java.time.ZoneId

private const val INITIAL_DAYS = 14L
private const val RECENT_DAYS = 7L
private const val LAST_SUMMARY_DAY = 6L
private const val ACCOUNT_CHECK_MS = 120000L

internal class M4RunSession(
    private val context: Context,
    private val state: M4State,
    private val consent: M4Consent,
    private val token: String,
) {
    private var checkedAt = -1L

    private suspend fun checkAccount() {
        if (!state.isCurrent(consent)) throw M4Pause(M4Status.OFF)
        val elapsed = SystemClock.elapsedRealtime()
        if (checkedAt < 0 || elapsed - checkedAt >= ACCOUNT_CHECK_MS) {
            if (readAccountBinding(token, consent.salt) != consent.binding) throw M4Pause(M4Status.ACCOUNT_CHANGED)
            checkedAt = elapsed
        }
    }

    suspend fun execute(progress: (M4Report) -> Unit): M4Report {
        checkAccount()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val window = m4Window(now, zone, if (consent.initial) INITIAL_DAYS else RECENT_DAYS)
        val api = M4CloudApi(token)
        val oxygen = api.batch(M4Metric.OXYGEN, window, zone)
        val energy = api.batch(M4Metric.ENERGY, window, zone)
        val today = now.atZone(zone).toLocalDate()
        val summaries = (0L..LAST_SUMMARY_DAY).map { api.steps(today.minusDays(it), zone, Instant.now()) }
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
        checkAccount()
        state.cacheStore.save(consent, summaries)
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
        val store = M4HealthStore(context, state, consent, metric, ::checkAccount)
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
