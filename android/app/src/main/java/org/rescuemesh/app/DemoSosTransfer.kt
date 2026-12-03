package org.rescuemesh.app

import java.nio.ByteBuffer
import java.time.Instant
import java.util.UUID

/** Direct radio drill carrying an ID and a synthetic category. */
internal data class DemoSosFrame(
    val id: UUID,
    val acknowledgement: Boolean,
    val category: SosCategory = SosCategory.MEDICAL,
) {
    fun encode(): ByteArray {
        val size = if (category == SosCategory.MEDICAL) LEGACY_FRAME_SIZE else FRAME_SIZE
        val buffer = ByteBuffer.allocate(size)
            .putInt(MAGIC)
            .put(if (acknowledgement) ACK else DATA)
            .putLong(id.mostSignificantBits)
            .putLong(id.leastSignificantBits)
        if (buffer.hasRemaining()) buffer.put((wireCategories.indexOf(category) + 1).toByte())
        return buffer.array()
    }

    fun toHistoryEntry(receivedAt: Instant) = TestSos(
        id, category, DEMO_NOTE, receivedAt,
    )

    companion object {
        const val DEMO_NOTE = "Nearby drill fixture (synthetic)"
        private const val MAGIC = 0x524D4431 // RMD1
        private const val LEGACY_FRAME_SIZE = 21
        private const val FRAME_SIZE = LEGACY_FRAME_SIZE + 1
        private const val DATA: Byte = 1
        private const val ACK: Byte = 2
        private val wireCategories = listOf(
            SosCategory.MEDICAL, SosCategory.EVACUATION, SosCategory.SUPPLIES, SosCategory.OTHER,
        )

        fun decode(bytes: ByteArray): DemoSosFrame? {
            if (bytes.size != LEGACY_FRAME_SIZE && bytes.size != FRAME_SIZE) return null
            val buffer = ByteBuffer.wrap(bytes)
            if (buffer.int != MAGIC) return null
            val kind = buffer.get()
            if (kind != DATA && kind != ACK) return null
            val id = UUID(buffer.long, buffer.long)
            if (id.version() != 4 || id.variant() != 2) return null
            val category = if (buffer.hasRemaining()) {
                wireCategories.getOrNull(buffer.get().toInt() - 1) ?: return null
            } else {
                SosCategory.MEDICAL
            }
            return DemoSosFrame(id, kind == ACK, category)
        }
    }
}
