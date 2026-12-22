package app.kinpulse.devices

import app.kinpulse.domain.SavedDevice
import kotlin.test.Test
import kotlin.test.assertEquals

class SavedDeviceStoreTest {

    private val device = SavedDevice(
        key = "KP-SIM-004821", name = "Aai's oximeter", serial = "KP-SIM-004821", label = "4821",
        identifier = "ABC", addedAtMillis = 1, lastSeenAtMillis = 2, manufacturer = "KinPulse", model = "PLX-SIM",
    )

    @Test fun emptyAtFirst() = assertEquals(emptyList(), SavedDeviceStore(InMemoryKeyValueStore()).load())

    @Test fun survivesARestart() {
        val disk = InMemoryKeyValueStore()
        val other = device.copy(key = "X", serial = null, label = null, autoConnect = false, model = null)
        SavedDeviceStore(disk).save(listOf(device, other))
        assertEquals(listOf(device, other), SavedDeviceStore(disk).load())
    }

    @Test fun awkwardNamesRoundTrip() {
        val disk = InMemoryKeyValueStore()
        val odd = listOf("tab\there", "line\nbreak", "back\\slash", "\\0", "", "आई 💚").map { device.copy(key = "k$it", name = it) }
        SavedDeviceStore(disk).save(odd)
        assertEquals(odd, SavedDeviceStore(disk).load())
    }

    @Test fun damagedLinesAreSkipped() {
        val disk = InMemoryKeyValueStore()
        SavedDeviceStore(disk).save(listOf(device))
        disk.put("saved_devices_v1", "garbage\n" + disk.get("saved_devices_v1") + "\na\tb")
        assertEquals(listOf(device), SavedDeviceStore(disk).load())
    }
}
