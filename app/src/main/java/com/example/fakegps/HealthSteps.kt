package com.example.fakegps

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.ceil

/**
 * Health Connect steps (feature branch).
 *
 * Writes step records into Health Connect in 5-minute chunks spread
 * over the minutes before now, at a walking-like cadence, instead of
 * one big lump. It only ADDS records: it cannot edit or delete steps
 * written by other apps, and Health Connect aggregate totals dedupe
 * overlapping activity data by the user's source-priority list, so
 * another app writing steps for the same minutes can hide part of
 * what was added. Reading apps (e.g. Pikmin Bloom in Health Connect
 * mode) may also sync with a delay or filter records themselves.
 */
object HealthSteps {
    private const val TAG = "HealthSteps"
    private const val CHUNK_MINUTES = 5
    const val MAX_STEPS = 100_000
    const val MAX_MINUTES = 24 * 60

    val PERMISSIONS: Set<String> = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getWritePermission(StepsRecord::class)
    )

    fun sdkStatus(context: Context): Int =
        try {
            HealthConnectClient.getSdkStatus(context)
        } catch (e: Exception) {
            AppLog.warn("Health Connect status failed", e, tag = TAG)
            HealthConnectClient.SDK_UNAVAILABLE
        }

    fun isAvailable(context: Context): Boolean =
        sdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    private fun client(context: Context): HealthConnectClient =
        HealthConnectClient.getOrCreate(context.applicationContext)

    private fun <T> async(work: () -> T, callback: (T?, Exception?) -> Unit) {
        Thread {
            var value: T? = null
            var error: Exception? = null
            try {
                value = work()
            } catch (e: Exception) {
                error = e
                AppLog.warn("Health Connect operation failed", e, tag = TAG)
            }
            Handler(Looper.getMainLooper()).post { callback(value, error) }
        }.start()
    }

    /** True when both read + write steps permission are granted. */
    fun checkPermission(context: Context, callback: (Boolean) -> Unit) {
        if (!isAvailable(context)) {
            callback(false)
            return
        }
        async({
            runBlocking {
                client(context).permissionController
                    .getGrantedPermissions()
                    .containsAll(PERMISSIONS)
            }
        }) { granted, _ -> callback(granted == true) }
    }

    /**
     * Today's step totals: (all sources, deduplicated by Health
     * Connect) to (only records written by this app). Null on error
     * or when read permission is missing.
     */
    fun todayTotals(context: Context, callback: (Pair<Long, Long>?) -> Unit) {
        if (!isAvailable(context)) {
            callback(null)
            return
        }
        async({
            val zone = ZoneId.systemDefault()
            val start = LocalDate.now(zone).atStartOfDay(zone).toInstant()
            val end = Instant.now()
            runBlocking {
                val c = client(context)
                val all = c.aggregate(
                    AggregateRequest(
                        metrics = setOf(StepsRecord.COUNT_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(start, end)
                    )
                )[StepsRecord.COUNT_TOTAL] ?: 0L
                val own = c.aggregate(
                    AggregateRequest(
                        metrics = setOf(StepsRecord.COUNT_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(start, end),
                        dataOriginFilter = setOf(
                            androidx.health.connect.client.records.metadata.DataOrigin(
                                context.packageName
                            )
                        )
                    )
                )[StepsRecord.COUNT_TOTAL] ?: 0L
                all to own
            }
        }) { totals, _ -> callback(totals) }
    }

    data class AddResult(val steps: Int, val minutes: Int, val recordIds: List<String>)

    /**
     * Add [totalSteps] spread over the last [minutes] minutes, in
     * 5-minute chunks ending now. Returns the inserted record ids so
     * the add can be undone.
     */
    fun addSteps(
        context: Context,
        totalSteps: Int,
        minutes: Int,
        callback: (AddResult?, Exception?) -> Unit
    ) {
        val steps = totalSteps.coerceIn(1, MAX_STEPS)
        val mins = minutes.coerceIn(1, MAX_MINUTES)
        async({
            val end = Instant.now()
            val start = end.minusSeconds(mins * 60L)
            val offset = ZoneOffset.systemDefault().rules.getOffset(end)
            val chunks = ceil(mins.toDouble() / CHUNK_MINUTES).toInt().coerceAtLeast(1)
            val stamp = System.currentTimeMillis()
            val records = mutableListOf<StepsRecord>()
            var remaining = steps
            for (i in 0 until chunks) {
                val chunkStartMin = i * CHUNK_MINUTES
                val chunkEndMin = minOf(mins, (i + 1) * CHUNK_MINUTES)
                val chunkMinutes = (chunkEndMin - chunkStartMin).coerceAtLeast(1)
                // Even share per chunk; the last chunk takes the rest
                // so the total is exact.
                val count = if (i == chunks - 1) {
                    remaining
                } else {
                    (steps.toLong() * chunkMinutes / mins).toInt()
                        .coerceIn(0, remaining)
                }
                remaining -= count
                if (count <= 0) continue
                records.add(
                    StepsRecord(
                        count = count.toLong(),
                        startTime = start.plusSeconds(chunkStartMin * 60L),
                        endTime = start.plusSeconds(chunkEndMin * 60L),
                        startZoneOffset = offset,
                        endZoneOffset = offset,
                        metadata = Metadata(
                            device = Device(
                                manufacturer = Build.MANUFACTURER,
                                model = Build.MODEL,
                                type = Device.TYPE_PHONE
                            ),
                            clientRecordId = "fakegps-steps-$stamp-$i",
                            recordingMethod =
                                Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED
                        )
                    )
                )
            }
            val ids = runBlocking { client(context).insertRecords(records) }
            AppLog.info(
                "Added $steps Health Connect steps over $mins min " +
                    "(${records.size} records)",
                tag = TAG
            )
            AddResult(steps, mins, ids)
        }, callback)
    }

    /** Delete records this app inserted earlier (undo one add). */
    fun deleteRecords(
        context: Context,
        recordIds: List<String>,
        callback: (Boolean) -> Unit
    ) {
        if (recordIds.isEmpty() || !isAvailable(context)) {
            callback(false)
            return
        }
        async({
            runBlocking {
                client(context).deleteRecords(
                    StepsRecord::class,
                    recordIdsList = recordIds,
                    clientRecordIdsList = emptyList()
                )
            }
            true
        }) { ok, _ -> callback(ok == true) }
    }

    /** Open Health Connect (manage data / permissions / priority). */
    fun openHealthConnect(context: Context): Boolean {
        val intents = listOf(
            try {
                HealthConnectClient.getHealthConnectManageDataIntent(context)
            } catch (_: Exception) {
                null
            },
            Intent("android.health.connect.action.HEALTH_HOME_SETTINGS"),
            context.packageManager
                .getLaunchIntentForPackage("com.google.android.apps.healthdata"),
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse(
                    "https://play.google.com/store/apps/details" +
                        "?id=com.google.android.apps.healthdata"
                )
            )
        )
        for (intent in intents) {
            if (intent == null) continue
            try {
                context.startActivity(intent)
                return true
            } catch (_: Exception) {
                // Try the next route.
            }
        }
        return false
    }
}
