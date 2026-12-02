package org.rescuemesh.app

import java.nio.ByteBuffer
import java.time.Instant
import java.util.UUID

/** Direct radio fixture. The fixed payload prevents transmission of participant-entered data. */
internal data class DemoSosFrame(val id: UUID, val acknowledgement: Boolean) {
    fun encode(): ByteArray = ByteBuffer.allocate(FRAME_SIZE)
        .putInt(MAGIC)
        .put(if (acknowledgement) ACK else DATA)
        .putLong(id.mostSignificantBits)
        .putLong(id.leastSignificantBits)
        .array()

    fun toHistoryEntry(receivedAt: Instant) = TestSos(
        id, SosCategory.MEDICAL, DEMO_NOTE, receivedAt,
    )

    companion object {
        const val DEMO_NOTE = "Nearby drill fixture (synthetic)"
        private const val MAGIC = 0x524D4431 // RMD1
        private const val FRAME_SIZE = 21
        private const val DATA: Byte = 1
        private const val ACK: Byte = 2

        fun decode(bytes: ByteArray): DemoSosFrame? {
            if (bytes.size != FRAME_SIZE) return null
            val buffer = ByteBuffer.wrap(bytes)
            if (buffer.int != MAGIC) return null
            val kind = buffer.get()
            if (kind != DATA && kind != ACK) return null
            val id = UUID(buffer.long, buffer.long)
            if (id.version() != 4 || id.variant() != 2) return null
            return DemoSosFrame(id, kind == ACK)
        }
    }
}
