package io.github.aimindseye.sablehealthbridge

import androidx.activity.ComponentActivity
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

private const val SYNC_WAIT_SECONDS = 10L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncRuntimeIntegrationTest {
    @Test
    fun workerWithNoConsentNeverCallsAndroidOrGoogleAccess() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            val worker = TestListenableWorkerBuilder<AutomaticSyncWorker>(context, inputData = Data.EMPTY).build()
            check(worker.doWork() == ListenableWorker.Result.success())
        }

    @Test
    fun realWorkerPausesWhenBackgroundHealthAccessIsUnavailable() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            check(!backgroundReadAvailable(context))
            val settings = SyncSettings(syncPreferences(context))
            val fixture = syncConsent()
            val consent = settings.enable(fixture.salt, fixture.binding, fixture.minutes)
            val input = workDataOf(SYNC_GENERATION to consent.generation)
            val worker = TestListenableWorkerBuilder<AutomaticSyncWorker>(context, inputData = input).build()
            check(worker.doWork() == ListenableWorker.Result.success())
            check(settings.current() == null)
            check(settings.report().status == SyncStatus.UNAVAILABLE)
        }

    @Test
    fun realForegroundAuthorizationStopsWhenFeatureUnavailable() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        val activity = controller.get()
        val outcomes = mutableListOf<SyncStatus>()
        val authorization = SyncAuthorization(activity, { error("Unexpected consent") }, { outcomes.add(it) })
        controller.setup()
        try {
            check(!backgroundReadAvailable(activity))
            authorization.request()
            check(outcomes == listOf(SyncStatus.UNAVAILABLE))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun periodicWorkIsUniqueAndCanBeCancelled() =
        runBlocking {
            val context = RuntimeEnvironment.getApplication()
            WorkManagerTestInitHelper.initializeTestWorkManager(context)
            val manager = WorkManager.getInstance(context)
            try {
                val scheduler = AndroidSyncScheduler(context)
                val consent = syncConsent()
                val legacy =
                    PeriodicWorkRequestBuilder<AutomaticSyncWorker>(30, TimeUnit.MINUTES)
                        .setInitialDelay(30, TimeUnit.MINUTES)
                        .setInputData(workDataOf(SYNC_GENERATION to consent.generation))
                        .build()
                manager
                    .enqueueUniquePeriodicWork(SYNC_PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, legacy)
                    .result
                    .get(SYNC_WAIT_SECONDS, TimeUnit.SECONDS)
                scheduler.schedule(consent, replace = false)
                scheduler.schedule(consent, replace = false)
                val first =
                    manager
                        .getWorkInfosForUniqueWork(SYNC_PERIODIC_WORK)
                        .get(SYNC_WAIT_SECONDS, TimeUnit.SECONDS)
                check(first.count { !it.state.isFinished } == 1)
                val active = first.single { !it.state.isFinished }
                check(active.state == WorkInfo.State.ENQUEUED)
                check(active.id == legacy.id && TRIGGER_SCHEMA_TAG in active.tags)
                scheduler.now(consent)
                scheduler.cancel()
                val after =
                    manager
                        .getWorkInfosForUniqueWork(SYNC_PERIODIC_WORK)
                        .get(SYNC_WAIT_SECONDS, TimeUnit.SECONDS)
                check(after.none { !it.state.isFinished })
            } finally {
                manager.cancelAllWork().result.get(SYNC_WAIT_SECONDS, TimeUnit.SECONDS)
                WorkManagerTestInitHelper.closeWorkDatabase()
            }
        }
}
