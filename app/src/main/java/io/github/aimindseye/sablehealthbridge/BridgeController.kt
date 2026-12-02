package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.Decision
import io.github.aimindseye.sablehealthbridge.core.SleepSession
import io.github.aimindseye.sablehealthbridge.core.scopeAccepted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope

internal interface BridgeServices {
    fun authorize()

    fun healthAvailable(): Boolean

    suspend fun healthAccess(): Boolean? = null

    fun requestPermissions()

    suspend fun provenance(access: String): String = "Diagnostic unavailable"

    suspend fun batch(access: String): SleepBatch

    suspend fun inspect(session: SleepSession): Decision

    suspend fun apply(
        session: SleepSession,
        decision: Decision,
    ): String
}

internal class BridgeController(
    scope: CoroutineScope,
    private val services: BridgeServices,
    private val boundPreview: (suspend () -> SleepBatch?)? = null,
) {
    private val operations = BridgeOperations(scope)
    var screen: ScreenState
        get() = operations.screen
        private set(value) {
            operations.screen = value
        }
    private var token: String? = null

    fun authorize() {
        if (screen.busy) return
        forget()
        screen = screen.copy(busy = true, message = "Authorizing sleep read access…")
        runCatching { services.authorize() }.onFailure { authorizationFailed() }
    }

    fun acceptAuthorization(
        scopes: Collection<String>,
        access: String?,
    ) {
        if (!scopeAccepted(scopes, access)) {
            token = null
            operations.clearBatch()
            screen = screen.copy(connected = false, provenanceReport = "")
            operations.fail("Sleep-only scope was not confirmed")
        } else {
            token = access
            operations.clearBatch()
            screen =
                screen.copy(
                    connected = true,
                    busy = false,
                    preview = null,
                    message = "Google sleep access authorized",
                    provenanceReport = "",
                )
        }
    }

    fun authorizationFailed(message: String = "Google authorization failed; verify Android OAuth registration") {
        token = null
        operations.clearBatch()
        screen = screen.copy(connected = false, provenanceReport = "")
        operations.fail(message)
    }

    suspend fun refreshPermissions() {
        val before = screen
        if (before.busy) return
        val granted =
            try {
                services.healthAccess()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        if (granted != null && screen === before) {
            if (!granted) operations.clearBatch()
            screen = screen.copy(permissions = granted, preview = screen.preview.takeIf { granted })
        }
    }

    fun requestHealth() {
        if (screen.busy) return
        screen = screen.copy(preview = null, permissions = false, busy = true)
        runCatching {
            if (services.healthAvailable()) {
                services.requestPermissions()
            } else {
                operations.fail("Health Connect unavailable or needs update")
            }
        }.onFailure { operations.fail("Unable to open Health Connect permissions") }
    }

    fun permissionsResult(granted: Boolean) {
        screen =
            screen.copy(
                permissions = granted,
                busy = false,
                preview = null,
                message = if (granted) "Sleep access granted" else "Sleep access not granted",
            )
    }

    fun preview(provenance: Boolean = false) {
        if (screen.busy) return
        if (provenance) {
            operations.inspectProvenance(token, services)
        } else {
            operations.previewSleep(token, boundPreview, services)
        }
    }

    fun selectRelative(step: Int) {
        if (screen.busy || operations.sessions.size < 2) return
        val index = (screen.sessionIndex + step).mod(operations.sessions.size)
        operations.execute("Checking selected sleep…") {
            operations.inspectAt(operations.sessions[index], index, services)
        }
    }

    fun applyPreview() {
        val candidate = screen.preview?.takeIf { it.decision.canWrite }
        val access = token
        if (screen.busy || screen.boundReadOnly) return
        if (candidate == null || access == null) return
        operations.execute("Rechecking both sources…") {
            val batch = services.batch(access)
            val fresh = batch.sessions.singleOrNull { it.key == candidate.session.key }
            if (fresh != candidate.session) throw Hold("Google sleep changed; preview again")
            val outcome = services.apply(requireNotNull(fresh), candidate.decision)
            screen = screen.copy(message = outcome)
        }
    }

    fun forget(force: Boolean = false) {
        if (screen.busy && !force) return
        token = null
        operations.clearBatch()
        screen =
            screen.copy(
                connected = false,
                preview = null,
                busy = false,
                message = "Local session cleared",
                provenanceReport = "",
            )
    }
}
