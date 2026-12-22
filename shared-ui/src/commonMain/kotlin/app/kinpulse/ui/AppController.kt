package app.kinpulse.ui

import app.kinpulse.ble.Advertisement
import app.kinpulse.ble.BleTransport
import app.kinpulse.ble.BleUnavailableException
import app.kinpulse.devices.Backoff
import app.kinpulse.devices.DeviceHandler
import app.kinpulse.devices.DeviceProfile
import app.kinpulse.devices.DeviceSession
import app.kinpulse.devices.SavedDeviceStore
import app.kinpulse.devices.SessionState
import app.kinpulse.domain.DeviceId
import app.kinpulse.domain.PulseOxReading
import app.kinpulse.domain.Quality
import app.kinpulse.domain.SavedDevice
import app.kinpulse.domain.SignalState
import app.kinpulse.protocol.KinPulseAdvert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A spot-check shown in History: from the device (indicated) or saved manually from the live stream. */
data class SpotCheck(
    val atMillis: Long,
    val spo2: Double,
    val pulse: Double,
    val quality: Quality,
    val fromDevice: Boolean,
    val deviceKey: String? = null,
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
    val deviceKey: String? = null,
)

/** One point in the History constellation: a periodic sample of the live stream. */
data class HistoryPoint(val atMillis: Long, val spo2: Double, val pulse: Double?, val quality: Quality, val deviceKey: String? = null)

data class RecordingState(val startedAtMillis: Long, val samples: List<PulseOxReading>)

/** A step of an ongoing connection. [fraction] fills the ring around the orb. */
data class ConnectProgress(val title: String, val hint: String, val fraction: Float?)

/** Why the phone can't look for oximeters at all. */
enum class BluetoothProblem { TURNED_OFF, NOT_ALLOWED }

/** An oximeter seen while adding one. [label] is null for devices that aren't KinPulse oximeters. */
data class FoundDevice(val identifier: String, val label: String?, val name: String?, val rssi: Int, val seenAtMillis: Long)

/** The "Add oximeter" flow, shown full screen above everything else. */
sealed interface AddState {
    data object GetReady : AddState
    data class Searching(val found: List<FoundDevice> = emptyList()) : AddState
    data object NotFound : AddState
    /** [step]: 0 connecting, 1 connected, 2 device checked, 3 serial read and waiting for a reading. */
    data class Connecting(val device: FoundDevice, val step: Int) : AddState
    data class Ready(val device: SavedDevice, val alreadyAdded: Boolean, val firstReading: PulseOxReading?) : AddState
    data class Problem(val message: String) : AddState
}

/** Everything the screens render. */
data class AppUiState(
    val personName: String = "Me",
    /** Oximeters the user has added, oldest first. */
    val devices: List<SavedDevice> = emptyList(),
    /** Key of the device that is connected, connecting, or was connected last. */
    val activeKey: String? = null,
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
    /** The link dropped a moment ago. After a short wait this becomes a calm "off" instead. */
    val linkLost: Boolean = false,
    val bluetooth: BluetoothProblem? = null,
    val add: AddState? = null,
) {
    val lastSpotCheck: SpotCheck? get() = spotChecks.lastOrNull()
    val connected: Boolean get() = session is SessionState.Streaming
    val activeDevice: SavedDevice? get() = devices.firstOrNull { it.key == activeKey }

    fun isLive(d: SavedDevice): Boolean = connected && d.key == activeKey

    /** A saved oximeter has turned on and we are joining it. No action needed from the user. */
    val progress: ConnectProgress? get() = if (latest != null) null else when (session) {
        is SessionState.Connecting -> ConnectProgress("Connecting", "Found it. Keep it close to your phone.", 0.4f)
        is SessionState.Discovering -> ConnectProgress("Checking the device", "This takes a moment.", 0.65f)
        is SessionState.Configuring -> ConnectProgress("Getting ready", "Almost there.", 0.85f)
        else -> null
    }

    val recovering: Boolean get() = linkLost && latest != null

    /** Readings kept for one device, counted for the "Remove" question. */
    fun readingCount(key: String): Int =
        historyPoints.count { it.deviceKey == key } + spotChecks.count { it.deviceKey == key } + sessions.count { it.deviceKey == key }
}

/**
 * Owns the devices the user has added and the live connection.
 *
 * Adding is something the user does once. Connecting is not: while the app is open it looks for
 * saved oximeters and joins whichever one turns on. A device that disappears is normal (most
 * oximeters switch off when the finger is removed), so after a short wait it shows as off.
 *
 * One device streams at a time for now. All state changes happen on [scope]'s dispatcher, which
 * must be single-threaded (the main thread in both apps).
 */
class AppController(
    private val transport: BleTransport,
    private val handler: DeviceHandler,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val store: SavedDeviceStore,
) {
    private val _ui = MutableStateFlow(AppUiState(devices = store.load()))
    val ui: StateFlow<AppUiState> = _ui

    private var job: Job? = null
    private var lostTimer: Job? = null
    private var lastHistorySample = 0L

    /** Device being added: known after connecting, saved once the flow reaches Ready. */
    private var candidate: SavedDevice? = null

    /** Identifier + device key pairs whose serial turned out not to match (same last four digits). */
    private val mismatched = mutableSetOf<Pair<String, String>>()

    /**
     * Starts looking for saved oximeters. Does nothing until one has been added, so iOS only asks
     * for Bluetooth permission once the user has read why, in the Add flow.
     */
    fun start() {
        if (job?.isActive == true || _ui.value.add != null) return
        launchExclusive { watch() }
    }

    // ------------------------------------------------------------ everyday use

    private fun launchExclusive(block: suspend CoroutineScope.() -> Unit) {
        val previous = job
        job = scope.launch {
            previous?.cancelAndJoin()
            block()
        }
    }

    private suspend fun watch() {
        while (_ui.value.devices.any { it.autoConnect }) {
            // Short scan windows, so that turning Bluetooth off or on is noticed.
            val hit = try {
                withTimeoutOrNull(SCAN_WINDOW_MS) { scanAds().mapNotNull { ad -> match(ad)?.let { ad to it } }.firstOrNull() }
                    .also { _ui.update { it.copy(bluetooth = null) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _ui.update { it.copy(bluetooth = e.asBluetoothProblem()) }
                null
            }
            if (hit != null) runDevice(hit.first, hit.second)
            delay(RETRY_MS)
        }
    }

    private fun scanAds() = transport.scan(setOf(handler.serviceUuid))

    private fun match(ad: Advertisement): SavedDevice? {
        val label = KinPulseAdvert.parse(ad.manufacturerData)?.label
        val candidates = _ui.value.devices.filter { it.autoConnect && (ad.identifier to it.key) !in mismatched }
        // A changed label means the phone has given this identifier to a different oximeter.
        return candidates.firstOrNull { it.identifier == ad.identifier && (label == null || label == it.label) }
            ?: candidates.firstOrNull { label != null && it.label == label }
    }

    private fun Throwable.asBluetoothProblem(): BluetoothProblem? = when ((this as? BleUnavailableException)?.reason) {
        BleUnavailableException.Reason.TURNED_OFF -> BluetoothProblem.TURNED_OFF
        BleUnavailableException.Reason.NOT_ALLOWED -> BluetoothProblem.NOT_ALLOWED
        null -> null
    }

    /**
     * One connection, from connecting until it ends. [expected] is the saved device we think this
     * is, or null while adding. Returns normally when the link is gone or the device is wrong.
     */
    private suspend fun runDevice(ad: Advertisement, expected: SavedDevice?) = coroutineScope {
        // No retries inside the session: after a drop we go back to scanning, which also finds
        // the device again when its Bluetooth address has changed.
        val session = DeviceSession(transport, handler, DeviceId(ad.identifier), this, Backoff(maxAttempts = 0))
        var accepted: String? = null
        // Never show one device's last value under another device's name.
        if (expected != null && expected.key != _ui.value.activeKey) {
            _ui.update { it.copy(activeKey = expected.key, profile = null, latest = null, recent = emptyList(), linkLost = false, lastReceivedMillis = null) }
        }
        val readings = launch {
            session.readings.collect { r -> accepted?.let { key -> if (r is PulseOxReading) onReading(r, key) } }
        }
        try {
            session.start()
            session.state.dropWhile { it is SessionState.Idle }.first { st ->
                when (st) {
                    is SessionState.Streaming -> {
                        val device = identify(ad, st.profile, expected)
                        if (device == null) {
                            // An unreadable serial may just be a bad read, so only a different one counts.
                            if (st.profile.info.serial != null && expected != null) mismatched += ad.identifier to expected.key
                            true // wrong oximeter: leave without showing any of its readings
                        } else {
                            accepted = device.key
                            onStreaming(device, st, adding = expected == null)
                            false
                        }
                    }
                    is SessionState.Failed, is SessionState.Unsupported -> {
                        if (st is SessionState.Unsupported) failAdding("This isn't a supported pulse oximeter.")
                        true
                    }
                    else -> {
                        _ui.update { it.copy(session = st) }
                        addStep(when (st) { is SessionState.Discovering -> 1; is SessionState.Configuring -> 2; else -> 0 })
                        false
                    }
                }
            }
        } finally {
            readings.cancel()
            withContext(NonCancellable) { session.stop() }
            onLinkEnded(wasLive = accepted != null)
        }
    }

    /** The device behind this connection, or null if it is not the one we were looking for. */
    private fun identify(ad: Advertisement, profile: DeviceProfile, expected: SavedDevice?): SavedDevice? {
        val info = profile.info
        if (expected != null && expected.serial != null && info.serial != expected.serial) return null
        val now = clock()
        val key = expected?.key ?: info.serial ?: ad.identifier
        val known = expected ?: _ui.value.devices.firstOrNull { it.key == key }
        val base = known ?: SavedDevice(
            key = key,
            name = "${_ui.value.personName.let { if (it == "Me") "My" else "$it's" }} oximeter".uniqueAmong(_ui.value.devices),
            serial = info.serial,
            label = KinPulseAdvert.parse(ad.manufacturerData)?.label,
            identifier = ad.identifier,
            addedAtMillis = now,
            lastSeenAtMillis = now,
        )
        return base.copy(
            identifier = ad.identifier, lastSeenAtMillis = now,
            manufacturer = info.manufacturer, model = info.model, firmware = info.firmware,
        )
    }

    private fun String.uniqueAmong(devices: List<SavedDevice>): String {
        val names = devices.map { it.name }
        return if (this !in names) this else generateSequence(2) { it + 1 }.map { "$this $it" }.first { it !in names }
    }

    private fun onStreaming(device: SavedDevice, state: SessionState.Streaming, adding: Boolean) {
        lostTimer?.cancel()
        if (_ui.value.activeKey != device.key) _ui.update { it.copy(recent = emptyList(), latest = null) }
        _ui.update { it.copy(session = state, profile = state.profile, activeKey = device.key, linkLost = false, bluetooth = null) }
        if (adding) {
            candidate = device
            addStep(3)
            // Don't hold the user here if no finger is in the oximeter yet.
            scope.launch { delay(FIRST_READING_WAIT_MS); if (candidate?.key == device.key) finishAdding() }
        } else {
            updateDevices { list -> list.map { if (it.key == device.key) device else it } }
        }
    }

    private fun onLinkEnded(wasLive: Boolean) {
        _ui.update { it.copy(session = SessionState.Idle, linkLost = wasLive && it.latest != null) }
        lostTimer?.cancel()
        if (_ui.value.latest != null) lostTimer = scope.launch { delay(LOST_GRACE_MS); showAsOff() }
    }

    private fun showAsOff() = _ui.update { if (it.connected) it else it.copy(latest = null, linkLost = false) }

    // ------------------------------------------------------------ adding

    fun openAdd() = _ui.update { it.copy(add = AddState.GetReady) }

    fun searchForNew() {
        candidate = null
        _ui.update { it.copy(add = AddState.Searching(), bluetooth = null) }
        launchExclusive {
            showAsOff()
            val search = coroutineContext[Job]
            val seen = mutableMapOf<String, FoundDevice>()
            val giveUp = launch {
                delay(SEARCH_TIMEOUT_MS)
                if ((_ui.value.add as? AddState.Searching)?.found?.isEmpty() == true) {
                    _ui.update { it.copy(add = AddState.NotFound) }
                    search?.cancel()
                }
            }
            val tidy = launch {
                while (true) {
                    delay(1_000)
                    if (seen.values.removeAll { clock() - it.seenAtMillis > FOUND_EXPIRY_MS }) publish(seen.values)
                }
            }
            try {
                scanAds().takeWhile { _ui.value.add is AddState.Searching }.collect { ad ->
                    val advert = KinPulseAdvert.parse(ad.manufacturerData)
                    // KinPulse oximeters show up only in setup mode; other makes have no such mode.
                    if (advert != null && !advert.setupMode) { if (seen.remove(ad.identifier) != null) publish(seen.values); return@collect }
                    val isNew = ad.identifier !in seen
                    seen[ad.identifier] = FoundDevice(ad.identifier, advert?.label, ad.name, ad.rssi, clock())
                    adverts[ad.identifier] = ad
                    if (isNew || clock() - lastPublish > 1_000) publish(seen.values)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failAdding(
                    when (e.asBluetoothProblem()) {
                        BluetoothProblem.TURNED_OFF -> "Bluetooth is off. Turn it on, then try again."
                        BluetoothProblem.NOT_ALLOWED -> "KinPulse isn't allowed to use Bluetooth. Turn it on for KinPulse in Settings, then try again."
                        null -> "The search couldn't start. Please try again."
                    },
                )
            } finally {
                giveUp.cancel(); tidy.cancel()
            }
        }
    }

    /** "I don't see mine": stops looking and shows what to check. */
    fun showNotFound() {
        if (_ui.value.add !is AddState.Searching) return
        _ui.update { it.copy(add = AddState.NotFound) }
        job?.cancel()
    }

    private val adverts = mutableMapOf<String, Advertisement>()
    private var lastPublish = 0L

    private fun publish(found: Collection<FoundDevice>) {
        lastPublish = clock()
        // Stable order, so a row never moves under the user's finger.
        val sorted = found.sortedWith(compareBy({ it.label == null }, { it.label }, { it.identifier }))
        _ui.update { if (it.add is AddState.Searching) it.copy(add = AddState.Searching(sorted)) else it }
    }

    fun addDevice(found: FoundDevice) {
        val ad = adverts[found.identifier] ?: return
        _ui.update { it.copy(add = AddState.Connecting(found, 0)) }
        launchExclusive {
            runDevice(ad, expected = null)
            if (_ui.value.add is AddState.Connecting) failAdding("Couldn't connect to the oximeter. Keep it close to your phone and try again.")
            else watch()
        }
    }

    private fun addStep(step: Int) = _ui.update { st ->
        (st.add as? AddState.Connecting)?.let { st.copy(add = it.copy(step = step)) } ?: st
    }

    private fun failAdding(message: String) {
        candidate = null
        _ui.update { if (it.add == null || it.add is AddState.Ready) it else it.copy(add = AddState.Problem(message)) }
    }

    private fun finishAdding() {
        val device = candidate ?: return
        if (_ui.value.add !is AddState.Connecting) return
        candidate = null
        val already = _ui.value.devices.any { it.key == device.key }
        updateDevices { list -> if (already) list.map { if (it.key == device.key) device else it } else list + device }
        _ui.update { it.copy(add = AddState.Ready(device, already, it.latest)) }
    }

    /** "Go to Home" on the last step: keeps the name the user typed. */
    fun completeAdd(name: String) {
        (_ui.value.add as? AddState.Ready)?.let { rename(it.device.key, name) }
        closeAdd()
    }

    /** Leaves the Add flow at any point. A device that wasn't saved yet is let go. */
    fun closeAdd() {
        val saved = _ui.value.add is AddState.Ready
        candidate = null
        adverts.clear()
        _ui.update { it.copy(add = null) }
        if (saved) { start(); return }
        launchExclusive { showAsOff(); watch() }
    }

    // ------------------------------------------------------------ managing

    private fun updateDevices(change: (List<SavedDevice>) -> List<SavedDevice>) {
        _ui.update { it.copy(devices = change(it.devices)) }
        store.save(_ui.value.devices)
    }

    fun rename(key: String, name: String) {
        val clean = name.trim().take(MAX_NAME)
        if (clean.isNotEmpty()) updateDevices { list -> list.map { if (it.key == key) it.copy(name = clean) else it } }
    }

    fun setAutoConnect(key: String, on: Boolean) {
        updateDevices { list -> list.map { if (it.key == key) it.copy(autoConnect = on) else it } }
        if (!on && _ui.value.activeKey == key) launchExclusive { showAsOff(); watch() } else start()
    }

    /** Works whether or not the oximeter is nearby. Readings stay unless [deleteReadings]. */
    fun remove(key: String, deleteReadings: Boolean) {
        val wasActive = _ui.value.activeKey == key
        updateDevices { list -> list.filterNot { it.key == key } }
        mismatched.removeAll { it.second == key }
        if (deleteReadings) _ui.update { st ->
            st.copy(
                historyPoints = st.historyPoints.filterNot { it.deviceKey == key },
                spotChecks = st.spotChecks.filterNot { it.deviceKey == key },
                sessions = st.sessions.filterNot { it.deviceKey == key },
                recent = if (wasActive) emptyList() else st.recent,
            )
        }
        if (wasActive) {
            _ui.update { it.copy(recording = null) }
            launchExclusive {
                _ui.update { it.copy(activeKey = null, profile = null, latest = null, linkLost = false, lastReceivedMillis = null) }
                watch()
            }
        }
    }

    // ------------------------------------------------------------ readings

    private fun onReading(r: PulseOxReading, key: String) {
        val now = clock()
        when (r.kind) {
            PulseOxReading.Kind.CONTINUOUS -> {
                // Decide sampling outside update{}: its lambda may re-run under contention.
                val point = if (r.storable && r.spo2Percent != null && now - lastHistorySample >= HISTORY_SAMPLE_MS) {
                    lastHistorySample = now
                    HistoryPoint(now, r.spo2Percent!!, r.pulseRateBpm, r.quality, key)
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
                finishAdding()
            }
            else -> {
                val spo2 = r.spo2Percent
                val pulse = r.pulseRateBpm
                if (r.storable && spo2 != null && pulse != null) {
                    val sc = SpotCheck(r.measuredAtMillis, spo2, pulse, r.quality, fromDevice = true, deviceKey = key)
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
        val sc = SpotCheck(clock(), spo2, pulse, r.quality, fromDevice = false, deviceKey = _ui.value.activeKey)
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
            deviceKey = _ui.value.activeKey,
        )
        _ui.update { it.copy(recording = null, sessions = it.sessions + summary) }
    }

    fun cancelRecording() = _ui.update { it.copy(recording = null) }

    companion object {
        const val SCAN_WINDOW_MS = 10_000L       // Android allows only 5 scan starts per 30 s
        const val RETRY_MS = 1_000L
        const val LOST_GRACE_MS = 15_000L
        const val SEARCH_TIMEOUT_MS = 20_000L
        const val FOUND_EXPIRY_MS = 6_000L
        const val FIRST_READING_WAIT_MS = 8_000L
        const val MAX_NAME = 40
        const val RECENT_SAMPLES = 300           // 5 min at 1 Hz
        const val HISTORY_SAMPLE_MS = 30_000L    // one constellation star every 30 s of streaming
        const val MAX_HISTORY_POINTS = 2_000
    }
}

private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

val PulseOxReading.isSimulated: Boolean get() = quality == Quality.SIMULATED
