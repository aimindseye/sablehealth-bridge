package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.aimindseye.sablehealthbridge.core.decodeM8Recovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class R103BackupAppTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val cloud = context.getSharedPreferences("sbr_m4_sync", Context.MODE_PRIVATE)
    private val sleep = syncPreferences(context)
    private val ring = context.getSharedPreferences(M8_RING_PREFS, Context.MODE_PRIVATE)
    private val journal = context.getSharedPreferences("sbr_m4_journal", Context.MODE_PRIVATE)

    @Test
    fun everyActiveRouteHasSpecificFailureAndNoStateMutation() {
        val store = bridgeBackupStore(context)
        listOf(
            sleep to BackupExportStage.SLEEP_ACTIVE,
            cloud to BackupExportStage.CLOUD_ACTIVE,
            ring to BackupExportStage.RING_ACTIVE,
        ).forEach { (prefs, stage) ->
            check(prefs.edit().putString("generation", "synthetic").commit())
            val error = runCatching { store.snapshot() }.exceptionOrNull() as BackupExportFailure
            check(error.stage == stage && prefs.contains("generation"))
            check(prefs.edit().remove("generation").commit())
        }
    }

    @Test
    fun populatedJournalRetainedAndMalformedRowsFailClosed() {
        val editor = journal.edit()
        repeat(1000) {
            editor.putString("m4-v1-" + it.toString(16).padStart(64, '0'), "a".repeat(64) + ":CONFIRMED")
        }
        check(editor.commit())
        val store = bridgeBackupStore(context)
        val values = store.snapshot()
        store.validate(values)
        val rows = decodeM8Recovery(values.filterKeys { it.startsWith("recovery/") })
        check(rows.size == 1000 && journal.all.size == 1000)
        check(journal.edit().putString("bad-row", "private fixture").commit())
        val error = runCatching { store.snapshot() }.exceptionOrNull() as BackupExportFailure
        check(error.stage == BackupExportStage.JOURNAL && journal.all.size == 1001)
    }

    @Test
    fun stageErrorsDoNotExposeExceptionMessagesAndCancellationPropagates() =
        runBlocking {
            val store = bridgeBackupStore(context)
            val session = BackupSession(store)
            for (stage in BackupExportStage.entries) {
                session.password = UUID.randomUUID().toString()
                session.confirmation = session.password
                session.transfer(true) { backupStage(stage) { error("private fixture") } }
                check(session.message.contains(stage.name) && !session.message.contains("private fixture"))
                check(session.password.isEmpty() && session.confirmation.isEmpty() && !session.busy)
            }
            val known = BackupExportFailure(BackupExportStage.CAPACITY)
            check(runCatching { backupStage(BackupExportStage.SNAPSHOT) { throw known } }.exceptionOrNull() === known)
            val cancelled = CancellationException("synthetic")
            val cancellation =
                runCatching { backupStage(BackupExportStage.SNAPSHOT) { throw cancelled } }.exceptionOrNull()
            check(cancellation === cancelled)
        }
}
