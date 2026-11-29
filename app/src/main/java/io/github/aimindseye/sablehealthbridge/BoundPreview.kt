package io.github.aimindseye.sablehealthbridge

import kotlinx.coroutines.CancellationException

/** Reuse only current, verified automatic consent; do not retain the resulting token or enable manual writes. */
internal suspend fun readBoundPreview(
    settings: SyncSettings,
    authorize: suspend () -> ProbeAuthorization,
    identity: suspend (String, String) -> String,
    read: suspend (String) -> SleepBatch,
): SleepBatch? {
    val consent = settings.current() ?: return null
    val access =
        try {
            silentAccess(authorize())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw Hold("Connect Google Health to preview; automatic sync consent is unchanged")
        }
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
