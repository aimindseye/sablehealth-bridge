package io.github.aimindseye.sablehealthbridge

import android.content.Context
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

private const val PREVIEW_AUTH_TIMEOUT_SECONDS = 30L

/** Reuse only current, verified automatic consent; do not retain the resulting token or enable manual writes. */
internal suspend fun readBoundPreview(
    settings: SyncSettings,
    authorize: suspend () -> ProbeAuthorization,
    identity: suspend (String, String) -> String,
    read: suspend (String) -> SleepBatch,
): SleepBatch? {
    val consent = settings.current() ?: return null
    val access = obtainBoundPreviewAccess(authorize)
    requireCurrentPreviewConsent(settings, consent)
    if (identity(access, consent.salt) != consent.binding) {
        throw Hold("Google account differs from automatic sync; no preview")
    }
    requireCurrentPreviewConsent(settings, consent)
    val batch = read(access)
    requireCurrentPreviewConsent(settings, consent)
    return batch
}

private fun requireCurrentPreviewConsent(
    settings: SyncSettings,
    consent: SyncConsent,
) {
    if (!settings.isCurrent(consent)) throw Hold("Automatic sync consent changed; preview again")
}

private suspend fun obtainBoundPreviewAccess(authorize: suspend () -> ProbeAuthorization): String =
    try {
        silentAccess(authorize())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        throw Hold("Connect Google Health to preview; automatic sync consent is unchanged")
    }

internal suspend fun androidBoundPreview(
    context: Context,
    read: suspend (String) -> SleepBatch,
): SleepBatch? =
    withContext(Dispatchers.IO) {
        val settings = SyncSettings(syncPreferences(context))
        readBoundPreview(
            settings,
            authorize = {
                val result =
                    Tasks.await(
                        Identity.getAuthorizationClient(context).authorize(probeAuthorizationRequest()),
                        PREVIEW_AUTH_TIMEOUT_SECONDS,
                        TimeUnit.SECONDS,
                    )
                ProbeAuthorization(result.hasResolution(), result.grantedScopes.orEmpty(), result.accessToken)
            },
            identity = ::readAccountBinding,
            read = read,
        )
    }
