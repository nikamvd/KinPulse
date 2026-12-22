package app.kinpulse.devices

import app.kinpulse.ble.BleTransport
import app.kinpulse.ble.GattConnection
import app.kinpulse.ble.LinkState
import app.kinpulse.domain.DeviceId
import app.kinpulse.domain.Reading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Connection lifecycle shown in the UI (DESIGN.md §6.3). */
sealed interface SessionState {
    data object Idle : SessionState
    data object Connecting : SessionState
    data object Discovering : SessionState
    data object Configuring : SessionState
    data class Streaming(val profile: DeviceProfile) : SessionState
    data class Reconnecting(val attempt: Int, val maxAttempts: Int, val delayMillis: Long, val lastError: String?) : SessionState
    data object Unsupported : SessionState
    data class Failed(val reason: String) : SessionState
}

/** Exponential backoff: base, 2×base, 4×base … capped at [maxDelayMillis]. */
data class Backoff(
    val baseMillis: Long = 1_000,
    val maxDelayMillis: Long = 30_000,
    val maxAttempts: Int = 8,
) {
    fun delayFor(attempt: Int): Long =
        (baseMillis shl (attempt - 1).coerceIn(0, 20)).coerceAtMost(maxDelayMillis)
}

/**
 * Owns one device connection: connect → discover → configure → stream, with automatic
 * reconnection. Readings from every (re)connection are re-emitted on [readings].
 */
class DeviceSession(
    private val transport: BleTransport,
    private val handler: DeviceHandler,
    private val deviceId: DeviceId,
    private val scope: CoroutineScope,
    private val backoff: Backoff = Backoff(),
    /**
     * Limit for each connect call until the first success. After that there is no limit:
     * iOS keeps a pending connect open and completes it when the device is back in range.
     */
    private val firstConnectTimeoutMillis: Long = 15_000,
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    val state: StateFlow<SessionState> = _state

    private val _readings = MutableSharedFlow<Reading>(extraBufferCapacity = 64)
    val readings: SharedFlow<Reading> = _readings

    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { runLoop() }
    }

    suspend fun stop() {
        job?.cancelAndJoin()
        job = null
        _state.value = SessionState.Idle
    }

    private suspend fun runLoop() {
        var attempt = 0
        var everConnected = false
        while (true) {
            var connection: GattConnection? = null
            val error: String? = try {
                _state.value = SessionState.Connecting
                connection = if (everConnected) transport.connect(deviceId.value)
                else withTimeoutOrNull(firstConnectTimeoutMillis) { transport.connect(deviceId.value) }
                    ?: throw IllegalStateException("Timed out while connecting")

                _state.value = SessionState.Discovering
                if (handler.serviceUuid !in connection.services()) {
                    _state.value = SessionState.Unsupported
                    connection.close()
                    return
                }

                _state.value = SessionState.Configuring
                val profile = handler.configure(connection)

                _state.value = SessionState.Streaming(profile)
                attempt = 0
                everConnected = true
                streamUntilDisconnected(connection)
            } catch (e: CancellationException) {
                connection?.runCatching { close() }
                throw e
            } catch (e: Throwable) {
                e.message ?: e::class.simpleName
            }
            connection?.runCatching { close() }

            attempt++
            if (attempt > backoff.maxAttempts) {
                _state.value = SessionState.Failed(error ?: "Connection lost")
                return
            }
            val wait = backoff.delayFor(attempt)
            _state.value = SessionState.Reconnecting(attempt, backoff.maxAttempts, wait, error)
            delay(wait)
        }
    }

    /** Collects readings until the link reports Disconnected. Returns normally on disconnect. */
    private suspend fun streamUntilDisconnected(connection: GattConnection): String? = coroutineScope {
        val collector = launch { handler.readings(connection, deviceId).collect { _readings.emit(it) } }
        val disconnected = connection.state.first { it is LinkState.Disconnected } as LinkState.Disconnected
        collector.cancel()
        disconnected.reason
    }
}
