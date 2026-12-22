package app.kinpulse.devices

import app.kinpulse.domain.SavedDevice

/** Smallest possible platform storage: NSUserDefaults on iOS, SharedPreferences on Android. */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

class InMemoryKeyValueStore : KeyValueStore {
    private val map = mutableMapOf<String, String>()
    override fun get(key: String) = map[key]
    override fun put(key: String, value: String) { map[key] = value }
}

/**
 * The list of added devices. It holds no health readings, only which devices to look for.
 * One line per device, fields separated by tabs; unreadable lines are skipped, not fatal.
 */
class SavedDeviceStore(private val store: KeyValueStore) {

    fun load(): List<SavedDevice> = store.get(KEY).orEmpty().lines().filter { it.isNotEmpty() }.mapNotNull(::decode)

    fun save(devices: List<SavedDevice>) = store.put(KEY, devices.joinToString("\n", transform = ::encode))

    private fun encode(d: SavedDevice): String = listOf(
        d.key, d.name, d.serial, d.label, d.identifier, d.addedAtMillis.toString(), d.lastSeenAtMillis.toString(),
        if (d.autoConnect) "1" else "0", d.manufacturer, d.model, d.firmware,
    ).joinToString("\t") { it?.let(::escape) ?: NULL }

    private fun decode(line: String): SavedDevice? {
        val f = line.split('\t').map { if (it == NULL) null else unescape(it) }
        if (f.size < FIELDS) return null
        return SavedDevice(
            key = f[0] ?: return null,
            name = f[1] ?: return null,
            serial = f[2],
            label = f[3],
            identifier = f[4] ?: return null,
            addedAtMillis = f[5]?.toLongOrNull() ?: return null,
            lastSeenAtMillis = f[6]?.toLongOrNull() ?: return null,
            autoConnect = f[7] != "0",
            manufacturer = f[8],
            model = f[9],
            firmware = f[10],
        )
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val ch = s[i++]
            if (ch != '\\' || i == s.length) { append(ch); continue }
            when (val e = s[i++]) { 't' -> append('\t'); 'n' -> append('\n'); 'r' -> append('\r'); else -> append(e) }
        }
    }

    private companion object {
        const val KEY = "saved_devices_v1"
        const val NULL = "\\0"
        const val FIELDS = 11
    }
}
