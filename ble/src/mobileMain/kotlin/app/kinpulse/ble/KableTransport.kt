package app.kinpulse.ble

import com.juul.kable.Peripheral
import com.juul.kable.Scanner
import com.juul.kable.State
import com.juul.kable.UnmetRequirementException
import com.juul.kable.UnmetRequirementReason
import com.juul.kable.WriteType
import com.juul.kable.characteristicOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Kable-backed [BleTransport] for Android and iOS.
 *
 * ⚠ Kable's API has changed across releases (UUID type, Peripheral factory, services API).
 * This file targets the version pinned in gradle/libs.versions.toml; if Gradle sync reports
 * unresolved symbols here, check Kable's README for that version. Nothing else depends on Kable.
 */
@OptIn(ExperimentalUuidApi::class)
class KableTransport(
    private val scope: CoroutineScope,
    private val companyId: Int,
) : BleTransport {

    private val seen = mutableMapOf<String, com.juul.kable.Advertisement>()

    override fun scan(serviceFilter: Set<BleUuid>): Flow<Advertisement> =
        Scanner {
            if (serviceFilter.isNotEmpty()) {
                filters { match { services = serviceFilter.map { Uuid.parse(it.value) } } }
            }
        }.advertisements
            .onEach { seen[it.identifier.toString()] = it }
            .map { ad ->
                Advertisement(
                    identifier = ad.identifier.toString(),
                    name = ad.name,
                    rssi = ad.rssi,
                    serviceUuids = ad.uuids.map { BleUuid(it.toString().lowercase()) }.toSet(),
                    // Kable reads the id as a signed 16-bit number on iOS, so 0xFFFF arrives as -1.
                    manufacturerData = ad.manufacturerData(companyId) ?: ad.manufacturerData(companyId.toShort().toInt()),
                )
            }
            .catch { e -> throw e.asUnavailable() ?: e }

    private fun Throwable.asUnavailable(): BleUnavailableException? = when {
        this is UnmetRequirementException && reason == UnmetRequirementReason.BluetoothDisabled ->
            BleUnavailableException(BleUnavailableException.Reason.TURNED_OFF, this)
        // Kable reports a refused permission as a plain IllegalStateException on iOS.
        message?.contains("authorized", ignoreCase = true) == true ->
            BleUnavailableException(BleUnavailableException.Reason.NOT_ALLOWED, this)
        else -> null
    }

    override suspend fun connect(identifier: String): GattConnection {
        val advertisement = seen[identifier] ?: error("Device $identifier not seen in a scan yet")
        val peripheral = Peripheral(advertisement)
        peripheral.connect()
        return KableConnection(peripheral, scope)
    }
}

@OptIn(ExperimentalUuidApi::class)
private class KableConnection(
    private val peripheral: Peripheral,
    scope: CoroutineScope,
) : GattConnection {

    override val state: StateFlow<LinkState> = peripheral.state
        .map {
            when (it) {
                is State.Connecting -> LinkState.Connecting
                is State.Connected -> LinkState.Connected
                is State.Disconnecting, is State.Disconnected -> LinkState.Disconnected(it.toString())
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, LinkState.Connected)

    private fun ch(service: BleUuid, characteristic: BleUuid) =
        characteristicOf(Uuid.parse(service.value), Uuid.parse(characteristic.value))

    override suspend fun services(): Set<BleUuid> =
        peripheral.services.value.orEmpty().map { BleUuid(it.serviceUuid.toString().lowercase()) }.toSet()

    override suspend fun read(service: BleUuid, characteristic: BleUuid): ByteArray =
        peripheral.read(ch(service, characteristic))

    override fun observe(service: BleUuid, characteristic: BleUuid): Flow<ByteArray> =
        peripheral.observe(ch(service, characteristic))

    override suspend fun write(service: BleUuid, characteristic: BleUuid, data: ByteArray, withResponse: Boolean) =
        peripheral.write(ch(service, characteristic), data, if (withResponse) WriteType.WithResponse else WriteType.WithoutResponse)

    override suspend fun close() = peripheral.disconnect()
}
