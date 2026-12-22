package app.kinpulse.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.db.SqlDriver
import app.kinpulse.domain.DeviceId
import app.kinpulse.domain.PulseOxReading
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow

/** Platform driver factory (Android / iOS / JVM-tests). */
expect class DriverFactory {
    fun create(): SqlDriver
}

fun createDatabase(driver: SqlDriver): KinPulseDatabase = KinPulseDatabase(driver)

/**
 * Persists spot-checks and session summaries. Continuous samples outside a session are
 * never stored (DESIGN.md §8.2); non-storable readings are rejected here as a safety net.
 */
class ReadingRepository(
    private val db: KinPulseDatabase,
    private val io: CoroutineDispatcher,
) {
    private val q get() = db.kinPulseQueries

    /** Returns false when the reading is not storable or is a duplicate. */
    fun save(r: PulseOxReading, sessionId: Long? = null): Boolean {
        if (!r.storable) return false
        val inserted = q.insertReading(
            device_id = r.deviceId.value,
            kind = r.kind.name,
            measured_at = r.measuredAtMillis,
            received_at = r.receivedAtMillis,
            time_source = r.timeSource.name,
            quality = r.quality.name,
            spo2 = r.spo2Percent,
            pulse_rate = r.pulseRateBpm,
            perfusion_index = r.perfusionIndexPercent,
            status_bits = r.measurementStatusBits.toLong(),
            sensor_bits = r.sensorStatusBits.toLong(),
            session_id = sessionId,
            raw_hex = r.rawHex,
            dedup_key = dedupKey(r),
        ).value
        return inserted > 0L // 0 when INSERT OR IGNORE skipped a duplicate
    }

    fun observe(deviceId: DeviceId, fromMillis: Long, toMillis: Long, includeSimulated: Boolean): Flow<List<Reading>> =
        q.readingsBetween(deviceId.value, fromMillis, toMillis, if (includeSimulated) 1L else 0L).asFlow().mapToList(io)

    companion object {
        /** Idempotency for re-delivered stored records (DESIGN.md §8.3). */
        fun dedupKey(r: PulseOxReading): String =
            listOf(r.deviceId.value, r.kind.name, r.measuredAtMillis / 1000, r.spo2Percent, r.pulseRateBpm).joinToString("|")
    }
}
