package bike.shared

import java.io.ByteArrayOutputStream
import java.util.UUID

/** Our own GATT service. The phone is the server and advertiser, the watch is the client. */
object Ble {
    val SERVICE: UUID = UUID.fromString("7b1e0001-5c3a-4f0e-9d51-2a6c8e40b155")
    val TO_WATCH: UUID = UUID.fromString("7b1e0002-5c3a-4f0e-9d51-2a6c8e40b155")
    val TO_PHONE: UUID = UUID.fromString("7b1e0003-5c3a-4f0e-9d51-2a6c8e40b155")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    const val MTU = 247
}

/** Splits a message into packets: 1 flag byte (1 = first, 2 = last) then payload. */
object Frames {
    fun split(msg: Msg, mtu: Int): List<ByteArray> {
        val data = msg.encode().toByteArray(Charsets.UTF_8)
        val size = (mtu - 3 - 1).coerceIn(19, 500)
        val n = maxOf(1, (data.size + size - 1) / size)
        return (0 until n).map { i ->
            val part = data.copyOfRange(i * size, minOf(data.size, (i + 1) * size))
            val flags = (if (i == 0) 1 else 0) or (if (i == n - 1) 2 else 0)
            byteArrayOf(flags.toByte()) + part
        }
    }
}

class Reassembler {
    private var buf: ByteArrayOutputStream? = null

    fun add(packet: ByteArray): Msg? {
        if (packet.isEmpty()) return null
        val flags = packet[0].toInt()
        if (flags and 1 != 0) buf = ByteArrayOutputStream()
        val b = buf ?: return null
        b.write(packet, 1, packet.size - 1)
        if (b.size() > 64_000) { buf = null; return null }
        if (flags and 2 == 0) return null
        buf = null
        return Msg.decode(b.toString("UTF-8"))
    }

    fun reset() { buf = null }
}
