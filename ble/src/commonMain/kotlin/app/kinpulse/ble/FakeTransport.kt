package app.kinpulse.ble

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * In-memory BLE peripheral for unit tests and UI previews.
 * Configure readable values with [readValues] and push notifications with [emit].
 */
class FakeTransport(
    private val advertisements: List<Advertisement> = emptyList(),
) : BleTransport {

    val connection = FakeGattConnection()

    override fun scan(serviceFilter: Set<BleUuid>): Flow<Advertisement> =
        advertisements.filter { ad -> serviceFilter.isEmpty() || ad.serviceUuids.any { it in serviceFilter } }.asFlow()

    override suspend fun connect(identifier: String): GattConnection {
        connection.linkState.value = LinkState.Connected
        return connection
    }
}

class FakeGattConnection : GattConnection {
    val linkState = MutableStateFlow<LinkState>(LinkState.Connecting)
    override val state: StateFlow<LinkState> get() = linkState

    val services = mutableSetOf<BleUuid>()
    val readValues = mutableMapOf<BleUuid, ByteArray>()
    val writes = mutableListOf<Pair<BleUuid, ByteArray>>()
    private val channels = mutableMapOf<BleUuid, Channel<ByteArray>>()

    private fun channel(c: BleUuid) = channels.getOrPut(c) { Channel(Channel.UNLIMITED) }

    /** Simulates a notification/indication from the peripheral. */
    fun emit(characteristic: BleUuid, value: ByteArray) {
        channel(characteristic).trySend(value)
    }

    fun disconnect(reason: String = "fake disconnect") {
        linkState.value = LinkState.Disconnected(reason)
        channels.values.forEach { it.close() }
    }

    override suspend fun services(): Set<BleUuid> = services

    override suspend fun read(service: BleUuid, characteristic: BleUuid): ByteArray =
        readValues[characteristic] ?: error("No fake value for $characteristic")

    override fun observe(service: BleUuid, characteristic: BleUuid): Flow<ByteArray> =
        channel(characteristic).receiveAsFlow()

    override suspend fun write(service: BleUuid, characteristic: BleUuid, data: ByteArray, withResponse: Boolean) {
        writes += characteristic to data
    }

    override suspend fun close() = disconnect("closed")
}
