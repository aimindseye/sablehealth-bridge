package io.github.aimindseye.sablehealthbridge

import kotlinx.coroutines.CancellationException

internal enum class BackupExportStage(
    val guidance: String,
) {
    SLEEP_ACTIVE("Stop Google sleep automatic sync first."),
    CLOUD_ACTIVE("Stop Google cloud automatic sync first."),
    RING_ACTIVE("Stop automatic native ring sync first."),
    SETTINGS("Stored settings or sync history failed validation. Preserve app data."),
    JOURNAL("Write-safety history failed validation. Preserve app data."),
    CAPACITY("Write-safety history exceeds backup capacity. Preserve app data."),
    SNAPSHOT("Could not capture or validate local backup data. Preserve app data."),
    PAYLOAD("Backup payload exceeds limits or failed validation. Preserve app data."),
    ENCRYPTION("Encryption failed. Re-enter the same passphrase; do not clear app data."),
    DESTINATION("Could not write the selected document. Choose local Downloads."),
    READBACK("Written backup could not be verified. Do not use this file for reset."),
}

internal class BackupExportFailure(
    val stage: BackupExportStage,
) : IllegalStateException(stage.name)

/** Only fixed stage codes leave this boundary; never retain or display exception contents. */
internal fun <T> backupStage(
    stage: BackupExportStage,
    action: () -> T,
): T =
    try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (known: BackupExportFailure) {
        throw known
    } catch (_: Exception) {
        throw BackupExportFailure(stage)
    }
