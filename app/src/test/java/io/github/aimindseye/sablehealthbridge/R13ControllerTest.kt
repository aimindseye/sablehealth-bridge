package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.Action
import io.github.aimindseye.sablehealthbridge.core.Decision
import io.github.aimindseye.sablehealthbridge.core.SLEEP_SCOPE
import io.github.aimindseye.sablehealthbridge.core.SleepSession
import io.github.aimindseye.sablehealthbridge.core.Stage
import io.github.aimindseye.sablehealthbridge.core.StageType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

internal fun testSleep(): SleepSession {
    val start = Instant.parse("2025-01-01T23:00:00Z")
    val stages =
        StageType.entries.mapIndexed { index, type ->
            Stage(start.plusSeconds(index * 600L), start.plusSeconds((index + 1) * 600L), type)
        }
    return SleepSession("fixture", start, stages.last().end, null, null, stages)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class R13ControllerTest {
    private val service = R13TestServices()
    private val controller = BridgeController(CoroutineScope(Dispatchers.Unconfined), service)

    @Test
    fun boundPreviewDoesNotAuthorizeManualWritesAndRefreshesAfterRestart() {
        val second = service.session.copy(key = service.session.key + "-second")
        service.extra = listOf(second)
        val restored =
            BridgeController(CoroutineScope(Dispatchers.Unconfined), service) {
                SleepBatch(listOf(service.session, second))
            }
        restored.preview()
        check(restored.screen.boundReadOnly && !restored.screen.connected)
        check(restored.screen.preview?.session == service.session)
        restored.selectRelative(1)
        check(restored.screen.preview?.session == second)
        restored.applyPreview()
        check(service.writes == 0 && service.authorizations == 0)
        restored.forget()
        restored.preview()
        check(restored.screen.boundReadOnly)
        restored.authorize()
        check(!restored.screen.boundReadOnly && restored.screen.preview == null)
        restored.acceptAuthorization(listOf(SLEEP_SCOPE), fixtureAccess)
        restored.preview()
        restored.applyPreview()
        check(service.writes == 1)
    }

    @Test
    fun permissionRefreshReportsActualAccessWithoutPrompting() =
        runBlocking {
            service.access = true
            controller.refreshPermissions()
            check(controller.screen.permissions && service.permissionCalls == 0)
            connect()
            controller.preview()
            service.access = false
            controller.refreshPermissions()
            check(!controller.screen.permissions && controller.screen.preview == null)
            service.failure = IllegalStateException()
            controller.refreshPermissions()
            check(!controller.screen.permissions)
            service.failure = null
            controller.authorize()
            service.access = true
            controller.refreshPermissions()
            check(controller.screen.busy && !controller.screen.permissions)
        }

    private fun connect() = controller.acceptAuthorization(listOf(SLEEP_SCOPE), fixtureAccess)
}

private val fixtureAccess = java.util.UUID.randomUUID().toString()

private class R13TestServices : BridgeServices {
    var session = testSleep()
    var extra = emptyList<SleepSession>()
    var decision = Decision(Action.INSERT)
    var authorizations = 0
    var permissionCalls = 0
    var reads = 0
    var inspections = 0
    var writes = 0
    var available = true
    var access: Boolean? = null
    var failure: Exception? = null
    var writeFailure: Exception? = null
    var pending: CompletableDeferred<Unit>? = null

    override fun authorize() {
        authorizations++
        failure?.let { throw it }
    }

    override fun healthAvailable(): Boolean = available

    override suspend fun healthAccess(): Boolean? {
        failure?.let { throw it }
        return access
    }

    override fun requestPermissions() {
        permissionCalls++
        failure?.let { throw it }
    }

    override suspend fun batch(access: String): SleepBatch {
        check(access == fixtureAccess)
        reads++
        pending?.await()
        failure?.let { throw it }
        return SleepBatch(listOf(session) + extra, diagnostics = "sanitized fixture")
    }

    override suspend fun inspect(session: SleepSession): Decision {
        check(session == this.session || session in extra)
        inspections++
        return decision
    }

    override suspend fun apply(
        session: SleepSession,
        decision: Decision,
    ): String {
        check((session == this.session || session in extra) && decision == this.decision)
        writes++
        writeFailure?.let { throw it }
        return "Imported and verified"
    }
}
