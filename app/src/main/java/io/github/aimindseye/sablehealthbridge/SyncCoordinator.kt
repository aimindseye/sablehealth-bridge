package io.github.aimindseye.sablehealthbridge

import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val scheduleLock = Mutex()

internal data class SyncUiState(
    val enabled: Boolean = false,
    val minutes: Int = DEFAULT_SYNC_MINUTES,
    val report: SyncReport = SyncReport(),
    val busy: Boolean = false,
    val notice: SyncStatus? = null,
    val history: List<SyncReport> = emptyList(),
)

internal class SyncCoordinator(
    private val activity: ComponentActivity,
    private val scheduler: SyncScheduler = AndroidSyncScheduler(activity),
    authorizationFactory: SyncAuthorizationFactory = SyncAuthorizationFactory(::SyncAuthorization),
    private val bindAccount: (String, String) -> String = { access, salt -> readAccountBinding(access, salt) },
) {
    private val prefs by lazy { syncPreferences(activity) }
    private val settings by lazy { SyncSettings(prefs) }
    private val authorization = authorizationFactory.create(activity, ::accept, ::fail)
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }
    var state by mutableStateOf(SyncUiState())
        private set

    fun observe() {
        prefs.registerOnSharedPreferenceChangeListener(listener)
        refresh()
    }

    fun unobserve() = prefs.unregisterOnSharedPreferenceChangeListener(listener)

    fun chooseInterval(minutes: Int) {
        if (!state.enabled && !state.busy && minutes in syncIntervals) {
            runCatching { settings.chooseInterval(minutes) }
                .onSuccess { state = state.copy(minutes = minutes) }
                .onFailure { fail(SyncStatus.FAILED) }
        }
    }

    fun enable() {
        if (!state.enabled && !state.busy) {
            state = state.copy(busy = true, notice = null)
            authorization.request()
        }
    }

    fun disable() {
        if (state.enabled && !state.busy) {
            state = state.copy(busy = true, notice = null)
            runCatching { settings.stop() }
                .onSuccess {
                    refresh()
                    activity.lifecycleScope.launch {
                        try {
                            scheduleLock.withLock { scheduler.cancel() }
                            state = state.copy(busy = false)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            fail(SyncStatus.FAILED)
                        }
                    }
                }.onFailure { fail(SyncStatus.FAILED) }
        }
    }

    fun syncNow(restore: Boolean = false) {
        val consent = settings.current()
        if (consent != null && !state.busy) {
            val trigger = if (restore) SyncTrigger.FOREGROUND else SyncTrigger.MANUAL
            launchSchedule(consent, restore, replace = false, trigger = trigger)
        }
    }

    private fun accept(grant: ProbeAuthorization) {
        if (!state.busy || state.enabled) return
        val minutes = state.minutes
        activity.lifecycleScope.launch {
            try {
                val consent =
                    withContext(Dispatchers.IO) {
                        val access = silentAccess(grant)
                        val salt = settings.salt()
                        val binding = bindAccount(access, salt)
                        settings.enable(salt, binding, minutes)
                    }
                state = state.copy(busy = false)
                refresh()
                launchSchedule(consent, restore = true, replace = true, trigger = SyncTrigger.ENABLE)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (stop: SyncHalt) {
                fail(stop.status)
            } catch (_: Exception) {
                fail(SyncStatus.AUTH_REQUIRED)
            }
        }
    }

    private fun launchSchedule(
        consent: SyncConsent,
        restore: Boolean,
        replace: Boolean,
        trigger: SyncTrigger,
    ) {
        activity.lifecycleScope.launch {
            try {
                scheduleLock.withLock {
                    if (restore && settings.isCurrent(consent)) scheduler.schedule(consent, replace)
                    if (settings.isCurrent(consent)) scheduler.now(consent, trigger)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                settings.record(consent, SyncReport(SyncStatus.PAUSED))
                fail(SyncStatus.FAILED)
            }
        }
    }

    private fun refresh() {
        val consent = settings.current()
        state =
            state.copy(
                enabled = consent != null,
                minutes = consent?.minutes ?: settings.interval(),
                report = settings.report(),
                history = settings.history(),
            )
    }

    private fun fail(status: SyncStatus) {
        state = state.copy(busy = false, notice = status)
        refresh()
    }
}
