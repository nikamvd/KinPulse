package app.kinpulse.simulator.gatt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.ParcelUuid
import app.kinpulse.protocol.GattUuids
import app.kinpulse.simulator.LogEntry
import app.kinpulse.simulator.SimulatorState
import java.util.UUID

/**
 * Advertises the Pulse Oximeter service UUID so the Health App's filtered scan finds us.
 * Note: Android advertises the phone's Bluetooth name; the simulator identity
 * (model/serial) is exposed through Device Information instead.
 */
@SuppressLint("MissingPermission")
class Advertiser(context: Context) {
    private val advertiser = context.getSystemService(BluetoothManager::class.java).adapter.bluetoothLeAdvertiser

    private val callback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            SimulatorState.advertising.value = true
            SimulatorState.log(LogEntry.Kind.EVENT, "ADVERTISING 0x1822")
        }

        override fun onStartFailure(errorCode: Int) {
            SimulatorState.advertising.value = false
            SimulatorState.log(LogEntry.Kind.EVENT, "ADVERTISE FAILED code=$errorCode")
        }
    }

    fun start() {
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .build()
        val data = AdvertiseData.Builder()
            .addServiceUuid(ParcelUuid(UUID.fromString(GattUuids.toUuidString(GattUuids.PULSE_OXIMETER_SERVICE))))
            .setIncludeDeviceName(false)
            .build()
        val scanResponse = AdvertiseData.Builder().setIncludeDeviceName(true).build()
        advertiser?.startAdvertising(settings, data, scanResponse, callback)
            ?: SimulatorState.log(LogEntry.Kind.EVENT, "BLE advertising not supported on this phone")
    }

    fun stop() {
        advertiser?.stopAdvertising(callback)
        SimulatorState.advertising.value = false
    }
}
