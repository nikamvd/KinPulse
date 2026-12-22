package app.kinpulse.simulator

import app.kinpulse.simulator.scenario.ManualValues
import app.kinpulse.simulator.scenario.Scenario
import app.kinpulse.simulator.scenario.SimConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Packet/event log entry shown on the Log tab (hex + decoded). */
data class LogEntry(val atMillis: Long, val kind: Kind, val text: String) {
    enum class Kind { TX, RX, EVENT }
}

/**
 * Process-wide state shared between the foreground service and the UI.
 * (A dev tool, so a singleton is fine; the Health App uses proper DI.)
 */
object SimulatorState {
    /** Serial number of the pretend oximeter; empty until MainActivity or the service loads it. */
    val serial = MutableStateFlow("")
    /** While set and in the future, the oximeter can be added in KinPulse. */
    val setupUntilMillis = MutableStateFlow<Long?>(null)

    val running = MutableStateFlow(false)
    val advertising = MutableStateFlow(false)
    val paused = MutableStateFlow(false)
    val scenario = MutableStateFlow(Scenario.HEALTHY)
    val manual = MutableStateFlow(ManualValues())
    val config = MutableStateFlow(SimConfig())
    val streamRateHz = MutableStateFlow(1.0)
    val centrals = MutableStateFlow<List<String>>(emptyList())
    val subscriptions = MutableStateFlow<Set<String>>(emptySet())
    val current = MutableStateFlow(Triple<Double?, Double?, Double?>(null, null, null)) // spo2, pulse, pai
    val sentCounts = MutableStateFlow(0 to 0) // notifications, indications
    val log = MutableStateFlow<List<LogEntry>>(emptyList())

    /** UI → service one-shot commands. */
    val commands = MutableSharedFlow<Command>(extraBufferCapacity = 8)

    sealed interface Command {
        data object SpotCheck : Command
        data object DropConnection : Command
        data object SendMalformed : Command
    }

    const val SETUP_MODE_MS = 120_000L

    fun log(kind: LogEntry.Kind, text: String) =
        log.update { (it + LogEntry(System.currentTimeMillis(), kind, text)).takeLast(300) }
}
