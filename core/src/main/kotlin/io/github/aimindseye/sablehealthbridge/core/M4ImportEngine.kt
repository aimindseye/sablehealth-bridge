package io.github.aimindseye.sablehealthbridge.core

/** The journal stores opaque identities, not source payloads. Reservations survive process death. */
data class M4Entry(val key: String, val fingerprint: String, val state: M4Journal)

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
    for (chunk in eligible.chunked(M4_WRITE_BATCH)) {
        ports.guard()
        val local = ports.read(chunk)
        val pending = mutableListOf<M4Observation>()
        val verified = mutableListOf<M4Entry>()
        for (point in chunk) {
            val entry = point.entry(binding, M4Journal.RESERVED)
            val previous = ports.journal(entry.key)
            when (
                m4Decision(
                    point, local, binding, previous?.state ?: M4Journal.ABSENT,
                    previous == null || previous.fingerprint == entry.fingerprint, energyQualified,
                )
            ) {
                M4Decision.INSERT -> pending.add(point)
                M4Decision.EXISTING -> verified.add(entry.copy(state = M4Journal.CONFIRMED))
                else -> report = report.copy(held = report.held + 1)
            }
        }
        ports.guard()
        if (verified.isNotEmpty()) ports.confirm(verified)
        report = report.copy(existing = report.existing + verified.size)
        if (pending.isNotEmpty()) {
            val reservations = pending.map { it.entry(binding, M4Journal.RESERVED) }
            ports.reserve(reservations)
            ports.guard()
            // Do not catch and retry an uncertain IPC. A reserved record is never blindly recreated.
            val after = try {
                ports.insert(pending)
                ports.guard()
                ports.read(pending)
            } catch (cancelled: java.util.concurrent.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return report.copy(held = report.held + pending.size, uncertain = true)
            }
            val confirmed = pending.filter { point ->
                val key = point.key(binding)
                val matching = after.filter { point.overlaps(it.observation) || it.ownKey == key }
                matching.size == 1 && matching.single().exact &&
                    matching.single().ownKey == key && matching.single().observation == point
            }
            ports.guard()
            ports.confirm(confirmed.map { it.entry(binding, M4Journal.CONFIRMED) })
            report = report.copy(inserted = report.inserted + confirmed.size)
            if (confirmed.size != pending.size) {
                return report.copy(held = report.held + pending.size - confirmed.size, uncertain = true)
            }
        }
    }
    return report
}

fun M4Observation.entry(binding: String, state: M4Journal): M4Entry = M4Entry(key(binding), fingerprint(binding), state)

/** Persist only transitions for a matching fingerprint. No deletion, reset, or automatic updates. */
fun m4JournalTransition(previous: M4Entry?, next: M4Entry): Boolean {
    if (next.state == M4Journal.ABSENT) return false
    if (previous == null) return true
    if (previous.key != next.key || previous.fingerprint != next.fingerprint) return false
    return next.state == M4Journal.CONFIRMED && previous.state != M4Journal.ABSENT
}
