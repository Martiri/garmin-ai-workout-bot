package it.franco.garmincoach.data

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Velocity
import androidx.health.connect.client.units.Volume
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.roundToInt

class HealthConnectManager(private val context: Context) {

    private val healthConnectClient by lazy {
        HealthConnectClient.getOrCreate(context)
    }

    // Identità hardware virtuale per sbloccare l'analisi Google Health / Fitbit
    private val simulatedDevice = Device(
        type = Device.TYPE_WATCH,
        manufacturer = "Google",
        model = "Pixel Watch 3"
    )

    private fun createMetadata(): Metadata {
        return Metadata(
            device = simulatedDevice,
            recordingMethod = Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED
        )
    }

    fun isAvailable(): Boolean {
        return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }

    suspend fun hasAllPermissions(): Boolean {
        val granted = healthConnectClient.permissionController.getGrantedPermissions()
        return REQUIRED_PERMISSIONS.all { it in granted }
    }

    suspend fun syncSleepSession(
        startTime: Instant,
        endTime: Instant,
        stages: List<SleepStageItem>,
        avgRespiration: Double?
    ) {
        val zoneOffset = ZoneId.systemDefault().rules.getOffset(startTime)
        val hcStages = stages.mapNotNull { item ->
            val stageType = when (item.stage.lowercase()) {
                "deep" -> SleepSessionRecord.STAGE_TYPE_DEEP
                "light" -> SleepSessionRecord.STAGE_TYPE_LIGHT
                "rem" -> SleepSessionRecord.STAGE_TYPE_REM
                "awake" -> SleepSessionRecord.STAGE_TYPE_AWAKE
                else -> null
            }
            stageType?.let {
                SleepSessionRecord.Stage(
                    startTime = item.startTime,
                    endTime = item.endTime,
                    stage = it
                )
            }
        }

        val sleepRecord = SleepSessionRecord(
            startTime = startTime,
            startZoneOffset = zoneOffset,
            endTime = endTime,
            endZoneOffset = zoneOffset,
            title = "Sonno Garmin (Pixel Watch)",
            notes = "Sincronizzato da Garmin AI Coach",
            stages = hcStages,
            metadata = createMetadata()
        )

        val recordsToInsert = mutableListOf<Record>(sleepRecord)

        if (avgRespiration != null && avgRespiration > 0) {
            val respRecord = RespiratoryRateRecord(
                time = startTime.plusSeconds((endTime.epochSecond - startTime.epochSecond) / 2),
                zoneOffset = zoneOffset,
                rate = avgRespiration,
                metadata = createMetadata()
            )
            recordsToInsert.add(respRecord)
        }

        healthConnectClient.insertRecords(recordsToInsert)
    }

    suspend fun syncHeartRate(
        startTime: Instant,
        endTime: Instant,
        samples: List<Pair<Instant, Long>>,
        restingHrBpm: Long?
    ) {
        val zoneOffset = ZoneId.systemDefault().rules.getOffset(startTime)
        val records = mutableListOf<Record>()

        if (samples.isNotEmpty()) {
            val sortedSamples = samples.sortedBy { it.first }
            val hrSamples = sortedSamples.map {
                HeartRateRecord.Sample(
                    time = it.first,
                    beatsPerMinute = it.second
                )
            }
            val safeStart = minOf(startTime, sortedSamples.first().first)
            val safeEnd = maxOf(endTime, sortedSamples.last().first)
            val hrRecord = HeartRateRecord(
                startTime = safeStart,
                startZoneOffset = zoneOffset,
                endTime = safeEnd,
                endZoneOffset = zoneOffset,
                samples = hrSamples,
                metadata = createMetadata()
            )
            records.add(hrRecord)
        }

        if (restingHrBpm != null && restingHrBpm > 0) {
            val rhrRecord = RestingHeartRateRecord(
                time = startTime,
                zoneOffset = zoneOffset,
                beatsPerMinute = restingHrBpm,
                metadata = createMetadata()
            )
            records.add(rhrRecord)
        }

        if (records.isNotEmpty()) {
            runCatching {
                healthConnectClient.insertRecords(records)
            }.onFailure { e ->
                android.util.Log.e("HealthConnect", "Errore insert HeartRate: ${e.message}")
            }
        }
    }

    suspend fun syncHrv(rmssdMs: Double, timestamp: Instant) {
        if (rmssdMs <= 0) return
        val zoneOffset = ZoneId.systemDefault().rules.getOffset(timestamp)
        val hrvRecord = HeartRateVariabilityRmssdRecord(
            time = timestamp,
            zoneOffset = zoneOffset,
            heartRateVariabilityMillis = rmssdMs,
            metadata = createMetadata()
        )
        healthConnectClient.insertRecords(listOf(hrvRecord))
    }

    suspend fun syncVo2Max(vo2Value: Double, timestamp: Instant) {
        if (vo2Value <= 0) return
        val zoneOffset = ZoneId.systemDefault().rules.getOffset(timestamp)
        val vo2Record = Vo2MaxRecord(
            time = timestamp,
            zoneOffset = zoneOffset,
            vo2MillilitersPerMinuteKilogram = vo2Value,
            measurementMethod = Vo2MaxRecord.MEASUREMENT_METHOD_OTHER,
            metadata = createMetadata()
        )
        runCatching {
            healthConnectClient.insertRecords(listOf(vo2Record))
        }.onFailure { e ->
            android.util.Log.w("HealthConnect", "syncVo2Max non critico: ${e.message}")
        }
    }

    suspend fun syncDailyActivity(
        startTime: Instant,
        endTime: Instant,
        steps: Long,
        caloriesKcal: Double,
        distanceMeters: Double
    ) {
        val zoneOffset = ZoneId.systemDefault().rules.getOffset(startTime)
        val records = mutableListOf<Record>()

        if (steps > 0) {
            records.add(
                StepsRecord(
                    startTime = startTime,
                    startZoneOffset = zoneOffset,
                    endTime = endTime,
                    endZoneOffset = zoneOffset,
                    count = steps,
                    metadata = createMetadata()
                )
            )
        }

        if (caloriesKcal > 0) {
            records.add(
                ActiveCaloriesBurnedRecord(
                    startTime = startTime,
                    startZoneOffset = zoneOffset,
                    endTime = endTime,
                    endZoneOffset = zoneOffset,
                    energy = Energy.kilocalories(caloriesKcal),
                    metadata = createMetadata()
                )
            )
        }

        if (distanceMeters > 0) {
            records.add(
                DistanceRecord(
                    startTime = startTime,
                    startZoneOffset = zoneOffset,
                    endTime = endTime,
                    endZoneOffset = zoneOffset,
                    distance = Length.meters(distanceMeters),
                    metadata = createMetadata()
                )
            )
        }

        if (records.isNotEmpty()) {
            runCatching {
                healthConnectClient.insertRecords(records)
            }.onFailure { e ->
                android.util.Log.w("HealthConnect", "syncDailyActivity non critico: ${e.message}")
            }
        }
    }

    data class SleepStageItem(
        val stage: String,
        val startTime: Instant,
        val endTime: Instant
    )

    companion object {
        val REQUIRED_PERMISSIONS = setOf(
            HealthPermission.getWritePermission(SleepSessionRecord::class),
            HealthPermission.getWritePermission(HeartRateRecord::class),
            HealthPermission.getWritePermission(RestingHeartRateRecord::class),
            HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getWritePermission(Vo2MaxRecord::class),
            HealthPermission.getWritePermission(RespiratoryRateRecord::class),
            HealthPermission.getWritePermission(StepsRecord::class),
            HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
            HealthPermission.getWritePermission(DistanceRecord::class)
        )
    }
}
