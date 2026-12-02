package io.github.aimindseye.sablehealthbridge

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.aimindseye.sablehealthbridge.core.SleepSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Holds observable UI state and owns the lifecycle of foreground operations. */
internal class BridgeOperations(
    private val scope: CoroutineScope,
) {
    var screen by mutableStateOf(ScreenState())
    var sessions = emptyList<SleepSession>()
        private set

    suspend fun showBatch(
        batch: SleepBatch,
        readOnly: Boolean,
        services: BridgeServices,
    ) {
        sessions = batch.sessions
        screen =
            screen.copy(
                sessionCount = sessions.size,
                heldCount = batch.heldCount,
                diagnostics = batch.diagnostics,
                boundReadOnly = readOnly,
            )
        if (sessions.isEmpty()) {
            screen = screen.copy(message = "No eligible completed sleep; review diagnostics")
        } else {
            inspectAt(sessions[0], 0, services)
        }
    }

    fun previewSleep(
        access: String?,
        boundPreview: (suspend () -> SleepBatch?)?,
        services: BridgeServices,
    ) {
        if (access == null && boundPreview == null) return fail("Connect Google Health first")
        clearBatch()
        execute("Reading recent sleep sessions…") {
            val batch =
                if (access != null) {
                    services.batch(access)
                } else {
                    boundPreview?.invoke() ?: throw Hold("Connect Google Health first")
                }
            showBatch(batch, access == null, services)
        }
    }

    fun inspectProvenance(
        token: String?,
        services: BridgeServices,
    ) {
        val access = token ?: return fail("Connect manually to inspect Google provenance")
        val schema = screen.diagnostics
        clearBatch()
        screen = screen.copy(diagnostics = schema, provenanceReport = "")
        execute("Reading source metadata…") {
            screen =
                screen.copy(
                    provenanceReport = services.provenance(access),
                    message = "Wearable provenance complete; no import",
                )
        }
    }

    fun clearBatch() {
        sessions = emptyList()
        screen = screen.copy(sessionCount = 0, sessionIndex = 0, heldCount = 0, diagnostics = "", boundReadOnly = false)
    }

    suspend fun inspectAt(
        session: SleepSession,
        index: Int,
        services: BridgeServices,
    ) {
        val decision = services.inspect(session)
        screen =
            screen.copy(
                preview = Preview(session, decision),
                permissions = true,
                sessionIndex = index,
                message = "Review before applying",
            )
    }

    fun execute(
        label: String,
        block: suspend () -> Unit,
    ) {
        screen = screen.copy(busy = true, preview = null, message = label)
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (hold: Hold) {
                fail(hold.label)
            } catch (_: Exception) {
                fail("Operation not confirmed; review permissions and records before retrying")
            } finally {
                screen = screen.copy(busy = false)
            }
        }
    }

    fun fail(message: String) {
        screen = screen.copy(busy = false, preview = null, message = message)
    }
}
