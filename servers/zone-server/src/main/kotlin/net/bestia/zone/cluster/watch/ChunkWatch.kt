package net.bestia.zone.cluster.watch

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.cluster.link.LinkProtocolException
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/**
 * A player's sim node tells the owner of a chunk that the player holds it, or no longer does.
 *
 * @property holds false when the account let the chunk go
 */
data class ChunkWatch(val accountId: Long, val chunk: ChunkPos, val holds: Boolean) {

  fun encode(): ByteArray {
    return ByteBuffer.allocate(SIZE)
      .putLong(accountId).putInt(chunk.x).putInt(chunk.y).putInt(chunk.z).put(if (holds) 1 else 0)
      .array()
  }

  companion object {
    private const val SIZE = Long.SIZE_BYTES + 3 * Int.SIZE_BYTES + 1

    fun decode(bytes: ByteArray): ChunkWatch {
      try {
        val buffer = ByteBuffer.wrap(bytes)

        return ChunkWatch(buffer.getLong(), ChunkPos(buffer.getInt(), buffer.getInt(), buffer.getInt()), buffer.get() != 0.toByte())
      } catch (_: BufferUnderflowException) {
        throw LinkProtocolException("Chunk watch of ${bytes.size} bytes ends too early")
      }
    }
  }
}
