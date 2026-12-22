package app.kinpulse.simulator.gatt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.ParcelUuid
import app.kinpulse.protocol.GattUuids
import app.kinpulse.protocol.KinPulseAdvert
import app.kinpulse.simulator.LogEntry
import app.kinpulse.simulator.SimulatorState
import java.util.UUID

/**
 * Advertises the Pulse Oximeter service UUID so the Health App's filtered scan finds us.
 * Also broadcasts the last four digits of the serial and whether setup mode is on, so KinPulse
 * can list it before connecting. The full serial is read from Device Information after connecting.
 *
 * Packet budget (31 bytes): flags 3 + service UUID 4 + manufacturer data 12 = 19.
 */
@SuppressLint("MissingPermission")
class Advertiser(context: Context) {
    private val advertiser = context.getSystemService(BluetoothManager::class.java).adapter.bluetoothLeAdvertiser

    private var active: AdvertiseCallback? = null

    // A new callback for each start: Android rejects one that it still considers in use.
    private fun newCallback() = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            SimulatorState.advertising.value = true
            SimulatorState.log(LogEntry.Kind.EVENT, "ADVERTISING 0x1822 · label ${advert?.label ?: "—"}${if (advert?.setupMode == true) " · setup mode" else ""}")
        }

        override fun onStartFailure(errorCode: Int) {
            SimulatorState.advertising.value = false
            SimulatorState.log(LogEntry.Kind.EVENT, "ADVERTISE FAILED code=$errorCode")
        }
    }

    private var advert: KinPulseAdvert? = null

    /** Starts, or restarts with new content. */
    fun start(content: KinPulseAdvert?) {
        active?.let { advertiser?.stopAdvertising(it) }
        advert = content
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .build()
        val data = AdvertiseData.Builder()
            .addServiceUuid(ParcelUuid(UUID.fromString(GattUuids.toUuidString(GattUuids.PULSE_OXIMETER_SERVICE))))
            .apply { content?.let { addManufacturerData(KinPulseAdvert.COMPANY_ID, it.encode()) } }
            .setIncludeDeviceName(false)
            .build()
        val scanResponse = AdvertiseData.Builder().setIncludeDeviceName(true).build()
        val callback = newCallback().also { active = it }
        advertiser?.startAdvertising(settings, data, scanResponse, callback)
            ?: SimulatorState.log(LogEntry.Kind.EVENT, "BLE advertising not supported on this phone")
    }

    fun stop() {
        active?.let { advertiser?.stopAdvertising(it) }
        active = null
        SimulatorState.advertising.value = false
    }
}
