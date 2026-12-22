package app.kinpulse.domain

/**
 * A device the user has added. Kept across app launches, and connected to automatically.
 *
 * @param key permanent identity: the serial number, or the Bluetooth identifier when the device
 *   has no serial. The Bluetooth identifier alone isn't enough: on iOS it differs per phone, and
 *   it can change over time.
 */
data class SavedDevice(
    val key: String,
    val name: String,
    val serial: String?,
    /** Last four digits of the serial as printed on the device, if it is a KinPulse device. */
    val label: String?,
    val identifier: String,
    val addedAtMillis: Long,
    val lastSeenAtMillis: Long,
    val autoConnect: Boolean = true,
    val manufacturer: String? = null,
    val model: String? = null,
    val firmware: String? = null,
)
