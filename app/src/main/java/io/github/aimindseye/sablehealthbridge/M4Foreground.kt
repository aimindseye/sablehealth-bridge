package io.github.aimindseye.sablehealthbridge

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.aimindseye.sablehealthbridge.core.m4ScopeAccepted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant

internal interface M4ForegroundPorts {
    fun authorize(generation: Long)

    suspend fun account(
        token: String,
        salt: String,
    ): String

    suspend fun preview(
        token: String,
        binding: String,
        salt: String,
    ): M4Preview

    fun permissions(
        generation: Long,
        requested: Set<String>,
    )

    fun schedule(consent: M4Consent)

    fun cancel()
}

internal class M4Foreground(
    private val state: M4State,
    private val scope: CoroutineScope,
    private val ports: M4ForegroundPorts,
) {
    private var access: String? = null
    private var binding: String? = null
    var busy by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var connected by mutableStateOf(false)
        private set
    var energyReady by mutableStateOf(false)
        private set
    var enabled by mutableStateOf(false)
        private set
    var message by mutableStateOf("New cloud sync is off until explicitly enabled.")
        private set
    var details by mutableStateOf("")
        private set
    var status by mutableStateOf("")
        private set
    var history by mutableStateOf("")
        private set
    private var job: Job? = null
    private var requestId = 0L
    private var pendingPermission = false
    private var pendingEnergy = false

    val permissionsResult: (Long, Set<String>) -> Unit = { generation, granted ->
        if (generation == requestId && pendingPermission) {
            pendingPermission = false
            val required = if (pendingEnergy) m4OxygenPermissions + m4EnergyPermissions else m4OxygenPermissions
            if (granted.containsAll(required)) {
                enable(true, pendingEnergy)
            } else {
                fail("Required measurement and background permissions not granted")
            }
        }
    }

    val syncNow: () -> Unit = {
        val grant = state.current()
        message =
            if (grant == null) {
                "Sync is off"
            } else if (runCatching { ports.schedule(grant) }.isSuccess) {
                "Sync requested"
            } else {
                "Scheduling failed"
            }
    }

    val authorizationFailure: (Long, String) -> Unit = { generation, reason ->
        if (generation == requestId && busy) fail(reason)
    }

    val authorizationCurrent: (Long) -> Boolean = { generation -> generation == requestId && busy }

    fun refresh() {
        val wasEnabled = enabled
        val current = state.current()
        enabled = current != null
        if (!wasEnabled && current != null) {
            message =
                if (current.oxygen || current.energy) {
                    "Measurement mode paused. Stop new cloud sync, then enable summaries only."
                } else {
                    "Cloud summary sync enabled. Android scheduling is best effort."
                }
        }
        val stopped = state.report().status
        if (wasEnabled && !enabled && stopped != M4Status.OFF) {
            message = "Cloud sync paused: ${stopped.name}. Authorize again to resume."
            details = ""
            ready = false
            energyReady = false
        }
        val report = m4ForegroundStatus(state)
        status = report.first
        history = report.second
    }

    fun connect() {
        if (busy || enabled) return
        access = null
        binding = null
        connected = false
        ready = false
        energyReady = false
        details = ""
        busy = true
        message = "Requesting activity and measurement read access…"
        val generation = ++requestId
        runCatching {
            ports.authorize(generation)
        }.onFailure { fail("Authorization unavailable") }
    }

    fun accept(
        generation: Long,
        scopes: Collection<String>,
        token: String?,
    ) {
        if (generation != requestId || !busy) return
        if (!m4ScopeAccepted(scopes, token)) {
            fail("Required read-only scopes not confirmed")
            return
        }
        job =
            scope.launch {
                try {
                    val salt = state.salt()
                    val account = ports.account(requireNotNull(token), salt)
                    if (generation != requestId) return@launch
                    state.bind(account)
                    binding = account
                    access = token
                    connected = true
                    message = "Google account bound. Preview before enabling new sync."
                    busy = false
                } catch (
                    cancelled: CancellationException,
                ) {
                    throw cancelled
                } catch (_: Exception) {
                    fail("Account not confirmed or changed; existing journal retained")
                }
            }
    }

    fun preview() {
        val (token, account) = access?.let { token -> binding?.let { token to it } } ?: return
        if (busy || enabled) return
        busy = true
        ready = false
        energyReady = false
        message = "Reading seven calendar days…"
        val generation = requestId
        job =
            scope.launch {
                try {
                    val results = ports.preview(token, account, state.salt())
                    if (generation != requestId) return@launch
                    val outcome = m4PreviewOutcome(results, account)
                    details = outcome.details
                    ready = outcome.ready
                    energyReady = outcome.energyReady
                    message = outcome.message
                    busy = false
                } catch (
                    cancelled: CancellationException,
                ) {
                    throw cancelled
                } catch (_: Exception) {
                    if (generation == requestId) fail("Preview incomplete; no writes")
                }
            }
    }

    fun requestImports(energy: Boolean) {
        val unavailable = !ready || busy || enabled
        if (unavailable || (energy && !energyReady)) return
        busy = true
        pendingPermission = true
        pendingEnergy = energy
        val requested = if (energy) m4OxygenPermissions + m4EnergyPermissions else m4OxygenPermissions
        runCatching { ports.permissions(requestId, requested) }.onFailure {
            pendingPermission = false
            fail("Permissions unavailable")
        }
    }

    fun enable(
        oxygen: Boolean,
        energy: Boolean,
    ) {
        val (token, account) = access?.let { token -> binding?.let { token to it } } ?: return
        val unavailable = !ready || enabled
        if (unavailable || (energy && !energyReady)) return
        busy = true
        val generation = requestId
        job =
            scope.launch {
                try {
                    check(ports.account(token, state.salt()) == account)
                    if (generation != requestId) return@launch
                    val grant = state.enable(account, oxygen, energy)
                    ports.schedule(grant)
                    access = null
                    binding = null
                    ready = false
                    connected = false
                    message = "Cloud sync enabled. Android scheduling is best effort."
                    busy = false
                    refresh()
                } catch (
                    cancelled: CancellationException,
                ) {
                    throw cancelled
                } catch (
                    _: Exception,
                ) {
                    runCatching {
                        state.stop()
                        ports.cancel()
                    }
                    fail("Unable to enable sync")
                }
            }
    }

    fun disconnect() {
        requestId++
        pendingPermission = false
        pendingEnergy = false
        job?.cancel()
        access = null
        binding = null
        ready = false
        connected = false
        busy = false
        details = ""
        message =
            if (runCatching {
                    state.stop()
                    ports.cancel()
                }.isSuccess
            ) {
                "Stopped and local summary cleared. Journal retained; Google grant unchanged."
            } else {
                "Stop could not be confirmed; check settings before retrying."
            }
        refresh()
    }

    private fun fail(reason: String) {
        access = null
        binding = null
        connected = false
        ready = false
        energyReady = false
        busy = false
        message = reason
    }

    fun close() {
        requestId++
        job?.cancel()
        access = null
        binding = null
    }
}

private const val M4_VISIBLE_RUNS = 3

internal fun m4ForegroundStatus(state: M4State): Pair<String, String> {
    val report = state.report()
    val last =
        state.lastSuccess().takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).toString() }
            ?: "Not yet completed"
    val cached = state.cacheStore.cached().firstOrNull()
    val history =
        state.history().take(M4_VISIBLE_RUNS).joinToString("\n", prefix = "Recent runs\n") {
            "${Instant.ofEpochMilli(it.finished)} · ${it.status.name} · ${it.inserted} inserted"
        }
    val status =
        "${report.status.name} · inserted ${report.inserted} · " +
            "existing ${report.existing} · held ${report.held}\n" +
            "Last successful run: $last\n" + (
                cached?.let {
                    "Provider steps (${it.summary.day}): ${it.summary.steps ?: "no data"}; " +
                        "${it.status.name}, ${it.summary.freshness(Instant.now())}"
                } ?: "No available summary"
            )
    return status to history
}
