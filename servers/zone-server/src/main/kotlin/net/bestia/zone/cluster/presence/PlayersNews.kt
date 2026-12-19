package net.bestia.zone.cluster.presence

import java.nio.ByteBuffer

/**
 * What one node tells about its players.
 *
 * @property isAll true when [plays] is every player of the node; false when it is only what changed
 * @property plays account to the master it plays
 * @property gone accounts that stopped playing there
 */
class PlayersNews(
  val isAll: Boolean,
  val plays: Map<Long, Long>,
  val gone: Set<Long>,
) {

  fun encode(): ByteArray {
    val buffer = ByteBuffer.allocate(1 + 2 * Int.SIZE_BYTES + (2 * plays.size + gone.size) * Long.SIZE_BYTES)
    buffer.put(if (isAll) 1 else 0).putInt(plays.size)
    plays.forEach { (accountId, masterId) -> buffer.putLong(accountId).putLong(masterId) }
    buffer.putInt(gone.size)
    gone.forEach { buffer.putLong(it) }

    return buffer.array()
  }

  companion object {
    fun decode(payload: ByteArray): PlayersNews {
      val buffer = ByteBuffer.wrap(payload)
      val isAll = buffer.get() == 1.toByte()
      val plays = HashMap<Long, Long>()
      repeat(buffer.int) { plays[buffer.long] = buffer.long }
      val gone = HashSet<Long>()
      repeat(buffer.int) { gone += buffer.long }

      return PlayersNews(isAll, plays, gone)
    }
  }
}
