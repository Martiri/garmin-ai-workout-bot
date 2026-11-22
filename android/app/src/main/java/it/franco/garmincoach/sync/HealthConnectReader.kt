package it.franco.garmincoach.sync

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * Lettore opzionale in sola lettura per Health Connect (Sonno, HRV RMSSD, FC a riposo).
 * Degrada silenziosamente quando Health Connect non è disponibile o mancano i permessi.
 */
class HealthConnectReader(private val context: Context) {

    enum class PermissionState(val label: String) {
        UNAVAILABLE("Health Connect non installato o non supportato"),
        PERMISSION_DENIED("Permessi non concessi (opzionale)"),
        GRANTED_FOREGROUND_ONLY("Autorizzato solo in primo piano"),
        GRANTED_WITH_BACKGROUND("Autorizzato (incluso background 06:00)")
    }

    data class DailyHealthConnectRecovery(
        val date: String,
        val sleepDurationSeconds: Long = 0L,
        val deepSleepSeconds: Long = 0L,
        val lightSleepSeconds: Long = 0L,
        val remSleepSeconds: Long = 0L,
        val awakeSeconds: Long = 0L,
        val hrvRmssdMs: Double = 0.0,
        val restingHrBpm: Long = 0L
    )

    data class HealthConnectReadResult(
        val status: String,
        val dailyByDate: Map<String, DailyHealthConnectRecovery>
    )

    fun isAvailable(): Boolean {
        return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }

    fun getRequiredPermissionsForRequest(): Set<String> {
        if (!isAvailable()) return BASE_READ_PERMISSIONS
        val client = HealthConnectClient.getOrCreate(context)
        val bgAvailable = runCatching {
            client.features.getFeatureStatus(
                HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND
            ) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)

        return if (bgAvailable) {
            BASE_READ_PERMISSIONS + HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
        } else {
            BASE_READ_PERMISSIONS
        }
    }

    suspend fun getPermissionState(): PermissionState {
        if (!isAvailable()) return PermissionState.UNAVAILABLE
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            if (!BASE_READ_PERMISSIONS.all { it in granted }) {
                PermissionState.PERMISSION_DENIED
            } else if (HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in granted) {
                PermissionState.GRANTED_WITH_BACKGROUND
            } else {
                PermissionState.GRANTED_FOREGROUND_ONLY
            }
        } catch (_: Exception) {
            PermissionState.UNAVAILABLE
        }
    }

    suspend fun readRecentRecovery(
        days: Int = 7,
        isBackground: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): HealthConnectReadResult {
        if (!isAvailable()) {
            return HealthConnectReadResult(status = "unavailable", dailyByDate = emptyMap())
        }

        val client = try {
            HealthConnectClient.getOrCreate(context)
        } catch (_: Exception) {
            return HealthConnectReadResult(status = "unavailable", dailyByDate = emptyMap())
        }

        val granted = try {
            client.permissionController.getGrantedPermissions()
        } catch (_: Exception) {
            return HealthConnectReadResult(status = "permission_check_failed", dailyByDate = emptyMap())
        }

        if (!BASE_READ_PERMISSIONS.all { it in granted }) {
            return HealthConnectReadResult(status = "permission_denied", dailyByDate = emptyMap())
        }

        if (isBackground && HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND !in granted) {
            return HealthConnectReadResult(
                status = "background_permission_missing",
                dailyByDate = emptyMap()
            )
        }

        val endInstant = Instant.now()
        val startInstant = LocalDate.now(zoneId)
            .minusDays(days.toLong().coerceAtLeast(1L))
            .atStartOfDay(zoneId)
            .toInstant()
        val range = TimeRangeFilter.between(startInstant, endInstant)

        return try {
            val sleepAcc = mutableMapOf<String, SleepAccumulator>()
            val sleepResp = client.readRecords(
                ReadRecordsRequest(
                    recordType = SleepSessionRecord::class,
                    timeRangeFilter = range
                )
            )
            for (rec in sleepResp.records) {
                val wakeDate = rec.endTime.atZone(rec.endZoneOffset ?: zoneId).toLocalDate().toString()
                val acc = sleepAcc.getOrPut(wakeDate) { SleepAccumulator() }
                if (rec.stages.isEmpty()) {
                    acc.totalSeconds += Duration.between(rec.startTime, rec.endTime).seconds.coerceAtLeast(0L)
                } else {
                    var sessionSleepSec = 0L
                    for (st in rec.stages) {
                        val dur = Duration.between(st.startTime, st.endTime).seconds.coerceAtLeast(0L)
                        when (st.stage) {
                            SleepSessionRecord.STAGE_TYPE_DEEP -> {
                                acc.deepSeconds += dur
                                sessionSleepSec += dur
                            }
                            SleepSessionRecord.STAGE_TYPE_LIGHT,
                            SleepSessionRecord.STAGE_TYPE_SLEEPING -> {
                                acc.lightSeconds += dur
                                sessionSleepSec += dur
                            }
                            SleepSessionRecord.STAGE_TYPE_REM -> {
                                acc.remSeconds += dur
                                sessionSleepSec += dur
                            }
                            SleepSessionRecord.STAGE_TYPE_AWAKE,
                            SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
                            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> {
                                acc.awakeSeconds += dur
                            }
                        }
                    }
                    acc.totalSeconds += if (sessionSleepSec > 0L) {
                        sessionSleepSec
                    } else {
                        Duration.between(rec.startTime, rec.endTime).seconds.coerceAtLeast(0L)
                    }
                }
            }

            val hrvByDate = mutableMapOf<String, MutableList<Double>>()
            val hrvResp = client.readRecords(
                ReadRecordsRequest(
                    recordType = HeartRateVariabilityRmssdRecord::class,
                    timeRangeFilter = range
                )
            )
            for (rec in hrvResp.records) {
                val d = rec.time.atZone(rec.zoneOffset ?: zoneId).toLocalDate().toString()
                if (rec.heartRateVariabilityMillis > 0.0) {
                    hrvByDate.getOrPut(d) { mutableListOf() }.add(rec.heartRateVariabilityMillis)
                }
            }

            val rhrByDate = mutableMapOf<String, MutableList<Long>>()
            val rhrResp = client.readRecords(
                ReadRecordsRequest(
                    recordType = RestingHeartRateRecord::class,
                    timeRangeFilter = range
                )
            )
            for (rec in rhrResp.records) {
                val d = rec.time.atZone(rec.zoneOffset ?: zoneId).toLocalDate().toString()
                if (rec.beatsPerMinute > 0L) {
                    rhrByDate.getOrPut(d) { mutableListOf() }.add(rec.beatsPerMinute)
                }
            }

            val allDates = (sleepAcc.keys + hrvByDate.keys + rhrByDate.keys).toSortedSet(reverseOrder())
            val out = LinkedHashMap<String, DailyHealthConnectRecovery>()
            for (d in allDates) {
                val s = sleepAcc[d]
                val hrvList = hrvByDate[d].orEmpty()
                val rhrList = rhrByDate[d].orEmpty()
                out[d] = DailyHealthConnectRecovery(
                    date = d,
                    sleepDurationSeconds = s?.totalSeconds ?: 0L,
                    deepSleepSeconds = s?.deepSeconds ?: 0L,
                    lightSleepSeconds = s?.lightSeconds ?: 0L,
                    remSleepSeconds = s?.remSeconds ?: 0L,
                    awakeSeconds = s?.awakeSeconds ?: 0L,
                    hrvRmssdMs = if (hrvList.isNotEmpty()) hrvList.average() else 0.0,
                    restingHrBpm = if (rhrList.isNotEmpty()) rhrList.average().roundToLong() else 0L
                )
            }

            HealthConnectReadResult(status = "ok", dailyByDate = out)
        } catch (_: SecurityException) {
            HealthConnectReadResult(status = "permission_denied", dailyByDate = emptyMap())
        } catch (_: Exception) {
            HealthConnectReadResult(status = "error", dailyByDate = emptyMap())
        }
    }

    private data class SleepAccumulator(
        var totalSeconds: Long = 0L,
        var deepSeconds: Long = 0L,
        var lightSeconds: Long = 0L,
        var remSeconds: Long = 0L,
        var awakeSeconds: Long = 0L
    )

    companion object {
        val BASE_READ_PERMISSIONS: Set<String> = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        )
    }
}
