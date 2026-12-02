package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.Decision
import io.github.aimindseye.sablehealthbridge.core.SLEEP_SCOPE
import io.github.aimindseye.sablehealthbridge.core.SleepSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProvenanceControllerCoverageTest {
    @Test
    fun requiresManualConsentAndCannotWrite() {
        val services = Fixture()
        val controller = BridgeController(CoroutineScope(Dispatchers.Unconfined), services)
        controller.preview(provenance = true)
        check(services.calls == 0 && controller.screen.message.contains("Connect manually"))
        controller.acceptAuthorization(listOf(SLEEP_SCOPE), services.access)
        controller.preview(provenance = true)
        check(controller.screen.busy && services.calls == 1)
        controller.preview(provenance = true)
        check(services.calls == 1)
        services.pending.complete(Unit)
        check(controller.screen.provenanceReport == "metadata fixture")
        check(controller.screen.preview == null && !controller.screen.busy)
        controller.applyPreview()
        services.fail = true
        controller.preview(provenance = true)
        check(controller.screen.provenanceReport.isEmpty() && !controller.screen.busy)
        controller.forget()
        controller.preview(provenance = true)
        check(services.calls == 2)
    }

    private class Fixture : BridgeServices {
        val access = UUID.randomUUID().toString()
        val pending = CompletableDeferred<Unit>()
        var calls = 0
        var fail = false

        override fun authorize() = Unit

        override fun healthAvailable(): Boolean = true

        override fun requestPermissions() = Unit

        override suspend fun provenance(access: String): String {
            check(access == this.access)
            calls++
            pending.await()
            check(!fail)
            return "metadata fixture"
        }

        override suspend fun batch(access: String): SleepBatch = error("Unexpected import read")

        override suspend fun inspect(session: SleepSession): Decision = error("Unexpected import inspection")

        override suspend fun apply(
            session: SleepSession,
            decision: Decision,
        ): String = error("Unexpected write")
    }
}
