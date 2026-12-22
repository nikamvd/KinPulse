package app.kinpulse.ui

import app.kinpulse.ble.BleTransport
import app.kinpulse.devices.DeviceHandler
import app.kinpulse.devices.DeviceProfile
import app.kinpulse.devices.DeviceSession
import app.kinpulse.devices.SessionState
import app.kinpulse.domain.DeviceId
import app.kinpulse.domain.PulseOxReading
import app.kinpulse.domain.Quality
import app.kinpulse.domain.SignalState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A spot-check shown in History: from the device (indicated) or saved manually from the live stream. */
data class SpotCheck(
    val atMillis: Long,
    val spo2: Double,
    val pulse: Double,
    val quality: Quality,
    val fromDevice: Boolean,
)

/** A finished recording session (DESIGN.md §8). Samples kept in memory until M4 persistence. */
data class RecordedSession(
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val sampleCount: Int,
    val steadyCount: Int,
    val spo2Min: Double?, val spo2Avg: Double?, val spo2Max: Double?,
    val pulseMin: Double?, val pulseAvg: Double?, val pulseMax: Double?,
    val weakSeconds: Int,
    val simulated: Boolean,
)

/** One point in the History constellation: a periodic sample of the live stream. */
data class HistoryPoint(val atMillis: Long, val spo2: Double, val pulse: Double?, val quality: Quality)

data class RecordingState(val startedAtMillis: Long, val samples: List<PulseOxReading>)

/** A step of an ongoing connection attempt. [fraction] is null while searching (length unknown). */
data class ConnectProgress(val title: String, val hint: String, val fraction: Float?)

/** Everything the Phase 1 screens render. */
data class AppUiState(
    val personName: String = "Me",
    val deviceName: String? = null,
    val deviceId: String? = null,
    val profile: DeviceProfile? = null,
    val session: SessionState = SessionState.Idle,
    val latest: PulseOxReading? = null,
    val lastReceivedMillis: Long? = null,
    /** Last ~5 min of continuous samples (in memory only, DESIGN.md §8.2). */
    val recent: List<PulseOxReading> = emptyList(),
    val spotChecks: List<SpotCheck> = emptyList(),
    val sessions: List<RecordedSession> = emptyList(),
    val historyPoints: List<HistoryPoint> = emptyList(),
    val recording: RecordingState? = null,
    /** Set right after a spot-check is saved, to show the "Spot-check saved" screen. */
    val justSaved: SpotCheck? = null,
    val scanning: Boolean = false,
    /** Why the last connection attempt ended, in plain words. Cleared when a new attempt starts. */
    val connectError: String? = null,
) {
    val lastSpotCheck: SpotCheck? get() = spotChecks.lastOrNull()
    val connected: Boolean get() = session is SessionState.Streaming

    /** Non-null from the tap on "Connect" until the first Streaming state, so the UI never looks idle. */
    val progress: ConnectProgress? get() {
        if (scanning) return ConnectProgress("Searching for your oximeter", "Make sure it's on and close to your phone.", null)
        return when (val s = session) {
            is SessionState.Connecting -> ConnectProgress("Connecting", "Found it. Keep it close to your phone.", 0.4f)
            is SessionState.Discovering -> ConnectProgress("Checking the device", "This takes a moment.", 0.65f)
            is SessionState.Configuring -> ConnectProgress("Getting ready", "Almost there.", 0.85f)
            is SessionState.Reconnecting -> ConnectProgress("Trying again", "Attempt ${s.attempt + 1}. Keep the oximeter close.", 0.2f)
            else -> null
        }
    }

    /** The link dropped after we had readings and we are trying to get it back. */
    val recovering: Boolean get() = latest != null && when (session) {
        is SessionState.Reconnecting, is SessionState.Connecting,
        is SessionState.Discovering, is SessionState.Configuring -> true
        else -> false
    }
}

/**
 * Phase 1 orchestration: scan for the first pulse oximeter, keep a [DeviceSession]
 * alive, and fold readings into [AppUiState].
 */
class AppController(
    private val transport: BleTransport,
    private val handler: DeviceHandler,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
) {
    private val _ui = MutableStateFlow(AppUiState())
    val ui: StateFlow<AppUiState> = _ui

    private var session: DeviceSession? = null
    private var job: Job? = null
    private var stopping: Job? = null
    private var lastHistorySample = 0L

    fun connectFirstDevice() {
        if (job?.isActive == true) return
        // Synchronous, so the very next frame already shows progress.
        _ui.update { it.copy(scanning = true, connectError = null, session = SessionState.Idle) }
        val pendingStop = stopping
        job = scope.launch {
            pendingStop?.join()
            try {
                val ad = withTimeoutOrNull(SCAN_TIMEOUT_MS) { transport.scan(setOf(handler.serviceUuid)).first() }
                if (ad == null) {
                    endAttempt("No oximeter found. Check that it's on and nearby, then try again.")
                    return@launch
                }
                // Hand over from scanning to Connecting in one update: no idle state in between.
                _ui.update { it.copy(scanning = false, session = SessionState.Connecting, deviceName = ad.name, deviceId = ad.identifier) }

                val s = DeviceSession(transport, handler, DeviceId(ad.identifier), scope).also { session = it }
                val readings = launch { s.readings.collect { r -> if (r is PulseOxReading) onReading(r) } }
                s.start()
                val end = s.state
                    .dropWhile { it is SessionState.Idle }
                    .onEach { st ->
                        _ui.update { it.copy(session = st, profile = (st as? SessionState.Streaming)?.profile ?: it.profile) }
                    }
                    .first { it is SessionState.Failed || it is SessionState.Unsupported }
                // Finish this job, otherwise "Try again" would be ignored.
                readings.cancel()
                endAttempt(
                    if (end is SessionState.Unsupported) "This device isn't a supported pulse oximeter."
                    else "Couldn't connect to the oximeter. Move it closer and try again.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                endAttempt("Couldn't start the search. Check that Bluetooth is on and allowed for KinPulse.")
            }
        }
    }

    private fun endAttempt(message: String) =
        _ui.update { it.copy(scanning = false, latest = null, connectError = message) }

    private fun onReading(r: PulseOxReading) {
        val now = clock()
        when (r.kind) {
            PulseOxReading.Kind.CONTINUOUS -> {
                // Decide sampling outside update{}: its lambda may re-run under contention.
                val point = if (r.storable && r.spo2Percent != null && now - lastHistorySample >= HISTORY_SAMPLE_MS) {
                    lastHistorySample = now
                    HistoryPoint(now, r.spo2Percent!!, r.pulseRateBpm, r.quality)
                } else null
                _ui.update { st ->
                val points = if (point != null) (st.historyPoints + point).takeLast(MAX_HISTORY_POINTS) else st.historyPoints
                st.copy(
                    latest = r,
                    lastReceivedMillis = now,
                    recent = (st.recent + r).takeLast(RECENT_SAMPLES),
                    historyPoints = points,
                    recording = st.recording?.let { rec -> rec.copy(samples = rec.samples + r) },
                )
                }
            }
            else -> {
                val spo2 = r.spo2Percent
                val pulse = r.pulseRateBpm
                if (r.storable && spo2 != null && pulse != null) {
                    val sc = SpotCheck(r.measuredAtMillis, spo2, pulse, r.quality, fromDevice = true)
                    _ui.update { it.copy(spotChecks = it.spotChecks + sc, justSaved = sc, lastReceivedMillis = now) }
                }
            }
        }
    }

    /** "Spot-check" button: saves the current live value if the signal allows it. Returns false if not. */
    fun saveSpotCheck(): Boolean {
        val r = _ui.value.latest ?: return false
        val spo2 = r.spo2Percent ?: return false
        val pulse = r.pulseRateBpm ?: return false
        if (!r.storable || r.signal == SignalState.NO_FINGER || r.signal == SignalState.DEVICE_ERROR) return false
        val sc = SpotCheck(clock(), spo2, pulse, r.quality, fromDevice = false)
        _ui.update { it.copy(spotChecks = it.spotChecks + sc, justSaved = sc) }
        return true
    }

    fun dismissSaved() = _ui.update { it.copy(justSaved = null) }

    fun startRecording() {
        if (_ui.value.recording != null) return
        _ui.update { it.copy(recording = RecordingState(clock(), emptyList())) }
    }

    fun stopRecording() {
        val rec = _ui.value.recording ?: return
        val steady = rec.samples.filter { it.storable && it.signal == SignalState.STEADY }
        val spo2 = steady.mapNotNull { it.spo2Percent }
        val pulse = steady.mapNotNull { it.pulseRateBpm }
        val summary = RecordedSession(
            startedAtMillis = rec.startedAtMillis,
            endedAtMillis = clock(),
            sampleCount = rec.samples.size,
            steadyCount = steady.size,
            spo2Min = spo2.minOrNull(), spo2Avg = spo2.averageOrNull(), spo2Max = spo2.maxOrNull(),
            pulseMin = pulse.minOrNull(), pulseAvg = pulse.averageOrNull(), pulseMax = pulse.maxOrNull(),
            weakSeconds = rec.samples.count { it.signal == SignalState.WEAK },
            simulated = rec.samples.any { it.quality == Quality.SIMULATED },
        )
        _ui.update { it.copy(recording = null, sessions = it.sessions + summary) }
    }

    fun cancelRecording() = _ui.update { it.copy(recording = null) }

    /** Disconnects, or cancels a search/connection attempt that is still running. */
    fun disconnect() {
        job?.cancel()
        job = null
        val old = session
        session = null
        _ui.update { it.copy(scanning = false, connectError = null, session = SessionState.Idle, latest = null, recording = null) }
        if (old != null) stopping = scope.launch { old.stop() }
    }

    companion object {
        const val SCAN_TIMEOUT_MS = 20_000L
        const val RECENT_SAMPLES = 300           // 5 min at 1 Hz
        const val HISTORY_SAMPLE_MS = 30_000L    // one constellation star every 30 s of streaming
        const val MAX_HISTORY_POINTS = 2_000
    }
}

private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

val PulseOxReading.isSimulated: Boolean get() = quality == Quality.SIMULATED
