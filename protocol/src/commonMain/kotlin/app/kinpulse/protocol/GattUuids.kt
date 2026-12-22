package app.kinpulse.protocol

/**
 * Bluetooth SIG assigned numbers used by KinPulse.
 * 16-bit values; expand with [toUuidString] for platform APIs.
 */
object GattUuids {
    const val BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"

    // Services
    const val PULSE_OXIMETER_SERVICE = 0x1822
    const val DEVICE_INFORMATION_SERVICE = 0x180A
    const val BATTERY_SERVICE = 0x180F

    // Pulse Oximeter characteristics
    const val PLX_SPOT_CHECK_MEASUREMENT = 0x2A5E   // Indicate
    const val PLX_CONTINUOUS_MEASUREMENT = 0x2A5F   // Notify
    const val PLX_FEATURES = 0x2A60                 // Read
    const val RECORD_ACCESS_CONTROL_POINT = 0x2A52  // Write, Indicate (Phase 1b)

    // Device Information characteristics
    const val MANUFACTURER_NAME = 0x2A29
    const val MODEL_NUMBER = 0x2A24
    const val SERIAL_NUMBER = 0x2A25
    const val FIRMWARE_REVISION = 0x2A26

    // Battery
    const val BATTERY_LEVEL = 0x2A19

    // Descriptors
    const val CLIENT_CHARACTERISTIC_CONFIGURATION = 0x2902

    /** e.g. 0x1822 -> "00001822-0000-1000-8000-00805f9b34fb" */
    fun toUuidString(shortUuid: Int): String =
        "0000" + shortUuid.toString(16).padStart(4, '0') + BASE_SUFFIX
}
