package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.m4Window
import java.time.Instant
import java.time.ZoneId

internal data class M4Preview(
    val oxygen: M4Batch,
    val energy: M4Batch,
    val summary: M4Summary,
    val samsung: Pair<Int, Int>,
    val summaryOnly: Boolean = false,
)

internal data class M4PreviewOutcome(
    val details: String,
    val ready: Boolean,
    val energyReady: Boolean,
    val message: String,
)

internal suspend fun readM4Preview(
    token: String,
    account: String,
    salt: String,
    summaryOnly: Boolean = false,
): M4Preview {
    val now = Instant.now()
    val zone = ZoneId.systemDefault()
    val window = m4Window(now, zone)
    check(readAccountBinding(token, salt) == account)
    val api = M4CloudApi(token)
    if (summaryOnly) {
        val summary = api.steps(now.atZone(zone).toLocalDate().minusDays(1), zone, Instant.now())
        check(readAccountBinding(token, salt) == account)
        val empty = M4Batch(emptyList(), 0, 0, 0)
        return M4Preview(empty, empty, summary, 0 to 0, summaryOnly = true)
    }
    val oxygen = api.batch(M4Metric.OXYGEN, window, zone)
    val energy = api.batch(M4Metric.ENERGY, window, zone)
    val summary = api.steps(now.atZone(zone).toLocalDate().minusDays(1), zone, Instant.now())
    val samsung = api.samsungPresence(window, zone)
    check(readAccountBinding(token, salt) == account)
    return M4Preview(oxygen, energy, summary, samsung)
}

internal fun m4PreviewOutcome(
    results: M4Preview,
    account: String,
): M4PreviewOutcome {
    if (results.summaryOnly) {
        return M4PreviewOutcome(
            "Previous day reconciled steps: ${results.summary.steps ?: "no data"}.",
            true,
            false,
            "Google Health access verified. Enable summaries to synchronize automatically.",
        )
    }
    val details =
        "Fitbit SpO₂: ${results.oxygen.records.size}; held ${results.oxygen.held}.\n" +
            "Energy preview: ${results.energy.records.size}; held ${results.energy.held}.\n" +
            "Samsung raw step records: ${results.samsung.first}; daily SpO₂: ${results.samsung.second}.\n" +
            "Other sources held: ${results.oxygen.other + results.energy.other}.\n" +
            "Previous day steps: ${results.summary.steps ?: "no data"}."
    val ready = results.oxygen.invalid == 0 && results.energy.invalid == 0
    val energyReady = ready && m4EnergyRoundTrip(results.energy.records, account)
    val conversion = if (energyReady) "passed" else "not qualified"
    val message =
        if (ready) {
            "Preview complete. No writes yet. Active energy conversion: $conversion."
        } else {
            "Malformed or out-of-window records held; sync not enabled."
        }
    return M4PreviewOutcome(details, ready, energyReady, message)
}
