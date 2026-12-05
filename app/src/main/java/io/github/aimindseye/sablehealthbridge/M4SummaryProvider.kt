package io.github.aimindseye.sablehealthbridge

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import androidx.core.net.toUri
import io.github.aimindseye.sablehealthbridge.core.M4Freshness
import java.time.Instant

internal const val M4_SUMMARY_AUTHORITY = "io.github.aimindseye.sablehealthbridge.cloudsummary"
internal const val M4_SUMMARY_PERMISSION = "io.github.aimindseye.sablehealthbridge.permission.READ_CLOUD_SUMMARY"
private const val HEALTH_PACKAGE = "io.github.aimindseye.sablehealth"
private const val M4_SUMMARY_MIME = "vnd.android.cursor.dir/vnd.sable.cloud-summary.v1"
private val m6ActivityUri = "content://$M4_SUMMARY_AUTHORITY/v2/activity".toUri()
private val m7RecoveryUri = "content://$M4_SUMMARY_AUTHORITY/v3/recovery".toUri()
private val summaryUris = setOf("content://$M4_SUMMARY_AUTHORITY/v1/steps".toUri(), m6ActivityUri, m7RecoveryUri)
internal val summaryColumns =
    arrayOf(
        "schema_version",
        "metric",
        "civil_date",
        "requested_zone",
        "source_policy",
        "unit",
        "retrieved_at",
        "value",
        "freshness",
        "sync_status",
        "last_success_at",
    )

/** Fixed, read-only, signature-protected local IPC. No raw samples, identifiers, account or token material. */
class M4SummaryProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun authorize(uri: Uri) {
        val ctx = requireNotNull(context)
        val uid = Binder.getCallingUid()
        val pm = ctx.packageManager
        require(uri in summaryUris) { "Unsupported summary path" }
        val expectedPackage =
            callingPackage == HEALTH_PACKAGE &&
                pm.getPackagesForUid(uid).orEmpty().contains(HEALTH_PACKAGE)
        val signed = pm.checkSignatures(uid, ctx.applicationInfo.uid) == PackageManager.SIGNATURE_MATCH
        val permission = ctx.checkCallingPermission(M4_SUMMARY_PERMISSION) == PackageManager.PERMISSION_GRANTED
        m4RequireSummaryCaller(expectedPackage, signed, permission)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        authorize(uri)
        m4ValidateSummaryQuery(projection, selection, selectionArgs, sortOrder)
        val state = M4State(requireNotNull(context))
        val now = Instant.now()
        return when (uri) {
            m6ActivityUri -> m6ActivityCursor(state, now)
            m7RecoveryUri -> m7RecoveryCursor(state, now)
            else -> m4SummaryCursor(state, now)
        }
    }

    override fun getType(uri: Uri): String {
        authorize(uri)
        return when (uri) {
            m6ActivityUri -> "vnd.android.cursor.dir/vnd.sable.cloud-summary.v2"
            m7RecoveryUri -> "vnd.android.cursor.dir/vnd.sable.cloud-summary.v3"
            else -> M4_SUMMARY_MIME
        }
    }

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri = throw UnsupportedOperationException("Read only")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("Read only")

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("Read only")
}

internal fun m4ValidateSummaryQuery(
    projection: Array<out String>?,
    selection: String?,
    selectionArgs: Array<out String>?,
    sortOrder: String?,
) {
    require(selection == null && selectionArgs == null && sortOrder == null)
    require(projection == null || projection.toList() == summaryColumns.toList())
}

internal fun m4SummaryCursor(
    state: M4State,
    now: Instant,
): Cursor {
    val cursor = MatrixCursor(summaryColumns)
    for (cached in state.cacheStore.cached()) {
        val summary = cached.summary
        val freshness =
            if (cached.status == M4Status.COMPLETE) {
                summary.freshness(now)
            } else {
                M4Freshness.STALE
            }
        cursor.addRow(
            arrayOf<Any?>(
                1,
                "steps",
                summary.day.toString(),
                summary.zone,
                "GOOGLE_DEFAULT_RECONCILED",
                "count",
                summary.retrieved.toString(),
                summary.steps,
                freshness.name,
                cached.status.name,
                state.lastSuccess(),
            ),
        )
    }
    return cursor
}

internal fun m4RequireSummaryCaller(
    expectedPackage: Boolean,
    signed: Boolean,
    permission: Boolean,
) {
    if (!expectedPackage || !signed || !permission) throw SecurityException("Summary caller not authorized")
}
