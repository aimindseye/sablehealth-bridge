package io.github.aimindseye.sablehealthbridge.core

/** The journal stores opaque identities, not source payloads. Reservations survive process death. */
data class M4Entry(
    val key: String,
    val fingerprint: String,
    val state: M4Journal,
)

data class M4ImportReport(
    val inserted: Int = 0,
    val existing: Int = 0,
    val held: Int = 0,
    val uncertain: Boolean = false,
)

interface M4ImportPorts {
    suspend fun guard()

    suspend fun read(points: List<M4Observation>): List<M4Local>

    fun journal(key: String): M4Entry?

    /** Atomically persist the entire batch before submission. Never overwrite an older reservation. */
    fun reserve(entries: List<M4Entry>)

    /** Atomically confirm matching fingerprints after readback, or record verified preexisting matches. */
    fun confirm(entries: List<M4Entry>)

    suspend fun insert(points: List<M4Observation>)
}

private const val M4_WRITE_BATCH = 50

/** All input must come from a complete, source-qualified cloud query; callers serialize runs. */
suspend fun m4Import(
    points: List<M4Observation>,
    binding: String,
    ports: M4ImportPorts,
    energyQualified: Boolean = false,
): M4ImportReport {
    val eligible = m4Unique(points)
    var report = M4ImportReport(held = points.size - eligible.size)
    val importer = M4ChunkImporter(binding, ports, energyQualified)
    for (chunk in eligible.chunked(M4_WRITE_BATCH)) {
        report = importer.run(chunk, report)
        if (report.uncertain) break
    }
    return report
}

private class M4ChunkImporter(
    private val binding: String,
    private val ports: M4ImportPorts,
    private val energyQualified: Boolean,
) {
    suspend fun run(
        chunk: List<M4Observation>,
        previousReport: M4ImportReport,
    ): M4ImportReport {
        ports.guard()
        val local = ports.read(chunk)
        val pending = mutableListOf<M4Observation>()
        val verified = mutableListOf<M4Entry>()
        var report = previousReport
        for (point in chunk) {
            val entry = point.entry(binding, M4Journal.RESERVED)
            val previous = ports.journal(entry.key)
            val context =
                M4DecisionContext(
                    binding,
                    previous?.state ?: M4Journal.ABSENT,
                    previous == null || previous.fingerprint == entry.fingerprint,
                    energyQualified,
                )
            when (m4Decision(point, local, context)) {
                M4Decision.INSERT -> pending.add(point)
                M4Decision.EXISTING -> verified.add(entry.copy(state = M4Journal.CONFIRMED))
                else -> report = report.copy(held = report.held + 1)
            }
        }
        ports.guard()
        if (verified.isNotEmpty()) ports.confirm(verified)
        report = report.copy(existing = report.existing + verified.size)
        return if (pending.isEmpty()) report else submit(pending, report)
    }

    private suspend fun submit(
        pending: List<M4Observation>,
        report: M4ImportReport,
    ): M4ImportReport {
        ports.reserve(pending.map { it.entry(binding, M4Journal.RESERVED) })
        ports.guard()
        // Never retry an uncertain submission. Reservation survives process death.
        val after =
            try {
                ports.insert(pending)
                ports.guard()
                ports.read(pending)
            } catch (cancelled: java.util.concurrent.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return report.copy(held = report.held + pending.size, uncertain = true)
            }
        val confirmed = pending.filter { point -> confirmed(point, after) }
        ports.guard()
        ports.confirm(confirmed.map { it.entry(binding, M4Journal.CONFIRMED) })
        return report.copy(
            inserted = report.inserted + confirmed.size,
            held = report.held + pending.size - confirmed.size,
            uncertain = confirmed.size != pending.size,
        )
    }

    private fun confirmed(
        point: M4Observation,
        after: List<M4Local>,
    ): Boolean {
        val key = point.key(binding)
        val matching = after.filter { point.overlaps(it.observation) || it.ownKey == key }.singleOrNull()
        if (matching == null) return false
        val sameRecord = matching.ownKey == key && matching.observation == point
        return sameRecord && matching.exact
    }
}

fun M4Observation.entry(
    binding: String,
    state: M4Journal,
): M4Entry = M4Entry(key(binding), fingerprint(binding), state)

/** Persist only transitions for a matching fingerprint. No deletion, reset, or automatic updates. */
fun m4JournalTransition(
    previous: M4Entry?,
    next: M4Entry,
): Boolean =
    when {
        next.state == M4Journal.ABSENT -> false
        previous == null -> true
        previous.key != next.key || previous.fingerprint != next.fingerprint -> false
        else -> next.state == M4Journal.CONFIRMED && previous.state != M4Journal.ABSENT
    }
