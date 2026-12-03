package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest

internal typealias M4EnergyPage = Pair<List<ActiveCaloriesBurnedRecord>, String?>

internal interface M4HealthGateway {
    suspend fun permissions(): Set<String>

    suspend fun oxygen(request: ReadRecordsRequest<OxygenSaturationRecord>): Pair<List<OxygenSaturationRecord>, String?>

    suspend fun energy(request: ReadRecordsRequest<ActiveCaloriesBurnedRecord>): M4EnergyPage

    suspend fun insert(records: List<Record>)
}

internal class AndroidM4HealthGateway(
    context: Context,
) : M4HealthGateway {
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    override suspend fun permissions(): Set<String> = client.permissionController.getGrantedPermissions()

    override suspend fun oxygen(request: ReadRecordsRequest<OxygenSaturationRecord>) =
        client.readRecords(request).let { it.records to it.pageToken }

    override suspend fun energy(request: ReadRecordsRequest<ActiveCaloriesBurnedRecord>) =
        client.readRecords(request).let { it.records to it.pageToken }

    override suspend fun insert(records: List<Record>) {
        client.insertRecords(records)
    }
}

internal data class M4HealthAccess(
    val gateway: M4HealthGateway,
    val checkAccount: suspend () -> Unit,
)
