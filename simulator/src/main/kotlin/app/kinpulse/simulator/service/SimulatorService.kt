package app.kinpulse.simulator.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import app.kinpulse.protocol.KinPulseAdvert
import app.kinpulse.protocol.codec.BleDateTime
import app.kinpulse.protocol.codec.toHex
import app.kinpulse.protocol.plx.PlxCodec
import app.kinpulse.simulator.LogEntry
import app.kinpulse.simulator.SimulatorState
import app.kinpulse.simulator.gatt.Advertiser
import app.kinpulse.simulator.gatt.PlxGattServer
import app.kinpulse.simulator.identity.IdentityStore
import app.kinpulse.simulator.scenario.Sample
import app.kinpulse.simulator.scenario.ScenarioEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/** Foreground service so advertising and streaming continue with the screen off (DESIGN.md §10.1). */
class SimulatorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = ScenarioEngine()
    private lateinit var gatt: PlxGattServer
    private lateinit var advertiser: Advertiser
    private var last: Sample? = null
    /** Bumped to advertise again after a disconnect, because some phones stop when a link opens. */
    private val restarts = MutableStateFlow(0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        if (SimulatorState.running.value) return START_STICKY

        if (SimulatorState.serial.value.isEmpty()) SimulatorState.serial.value = IdentityStore(this).loadOrCreate()
        gatt = PlxGattServer(
            this,
            featuresValue = { PlxCodec.encodeFeatures(ScenarioEngine.features(SimulatorState.config.value)) },
            serial = { SimulatorState.serial.value },
            onDisconnected = { restarts.update { it + 1 } },
        )
        gatt.open()
        advertiser = Advertiser(this)
        SimulatorState.running.value = true

        scope.launch {
            combine(SimulatorState.serial, SimulatorState.setupUntilMillis, restarts) { serial, until, n -> Triple(serial, until != null, n) }
                .distinctUntilChanged()
                .collect { (serial, setup, _) -> advertiser.start(KinPulseAdvert.labelOf(serial)?.let { KinPulseAdvert(it, setup) }) }
        }
        // A different serial is a different oximeter, so whoever was connected must let go.
        scope.launch { SimulatorState.serial.drop(1).collect { gatt.dropAllConnections() } }
        scope.launch { streamLoop() }
        scope.launch { SimulatorState.scenario.collect { engine.switchTo(it, nowSec()) } }
        scope.launch { SimulatorState.commands.collect(::handle) }
        return START_STICKY
    }

    private fun nowSec() = System.nanoTime() / 1e9

    private suspend fun streamLoop() {
        while (scope.isActive) {
            val periodMs = (1000 / SimulatorState.streamRateHz.value.coerceIn(0.5, 4.0)).toLong()
            if (!SimulatorState.paused.value) {
                val s = engine.tick(nowSec(), SimulatorState.config.value, SimulatorState.manual.value)
                last = s
                SimulatorState.current.value = Triple(s.spo2, s.pulse, s.perfusion)
                val bytes = PlxCodec.encodeContinuous(s.measurement)
                val n = gatt.notifyContinuous(bytes)
                if (n > 0) {
                    SimulatorState.sentCounts.value = SimulatorState.sentCounts.value.let { it.first + 1 to it.second }
                    SimulatorState.log(LogEntry.Kind.TX, "NOTIFY 2A5F ${bytes.toHex()}  ·  SpO₂ ${s.spo2 ?: "—"} PR ${s.pulse ?: "—"}")
                }
            }
            delay(periodMs)
        }
    }

    private fun handle(cmd: SimulatorState.Command) {
        when (cmd) {
            SimulatorState.Command.SpotCheck -> {
                val s = last ?: return
                val now = LocalDateTime.now()
                val ts = BleDateTime(now.year, now.monthValue, now.dayOfMonth, now.hour, now.minute, now.second)
                val bytes = PlxCodec.encodeSpotCheck(engine.spotCheck(s, ts, SimulatorState.config.value))
                val n = gatt.indicateSpotCheck(bytes)
                if (n > 0) {
                    SimulatorState.sentCounts.value = SimulatorState.sentCounts.value.let { it.first to it.second + 1 }
                    SimulatorState.log(LogEntry.Kind.TX, "IND 2A5E ${bytes.toHex()}")
                } else {
                    SimulatorState.log(LogEntry.Kind.EVENT, "Spot-check not sent (no subscriber or awaiting confirmation)")
                }
            }
            SimulatorState.Command.DropConnection -> {
                SimulatorState.log(LogEntry.Kind.EVENT, "FAULT drop connection")
                gatt.dropAllConnections()
            }
            SimulatorState.Command.SendMalformed -> {
                val bad = byteArrayOf(0x0C, 0x62) // flags promise status fields, payload truncated
                gatt.notifyContinuous(bad)
                SimulatorState.log(LogEntry.Kind.TX, "FAULT malformed 2A5F ${bad.toHex()}")
            }
        }
    }

    private fun startInForeground() {
        val channelId = "simulator"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channelId, "Device simulator", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("KinPulse simulator running")
            .setContentText("Advertising a pulse oximeter (0x1822)")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, 1, notification, type)
    }

    override fun onDestroy() {
        scope.cancel()
        if (::advertiser.isInitialized) advertiser.stop()
        if (::gatt.isInitialized) gatt.close()
        SimulatorState.running.value = false
        super.onDestroy()
    }
}
