package net.bestia.zone.ecs.core

import net.bestia.zone.util.EntityId

/**
 * Snowflake-style [EntityId] generator (timestamp | node | sequence). Produces ids in the same
 * space the project used before (via the old `net.bestia.zone.ecs.EntityIdGenerator`) so entity ids
 * stay unique and roughly monotonic across the zone.
 */
class SnowflakeEntityIdGenerator(
  private val nodeId: Int = 1,
  private val epochMillis: Long = 1704067200000L, // 2024-01-01 as custom epoch
  private val clock: () -> Long = java.lang.System::currentTimeMillis,
): EntityIdGenerator {
  init {
    require(nodeId in 0..255) { "Node ID must be between 0 and 255" }
  }

  private var lastTimestamp = -1L
  private var sequence = 0

  @Synchronized
  override fun nextId(): EntityId {
    // A clock set back does not take the ids back with it: they go on from the last one until it has caught up.
    var currentTimestamp = maxOf(clock(), lastTimestamp)

    if (currentTimestamp == lastTimestamp) {
      sequence++
      if (sequence > MAX_SEQUENCE) {
        currentTimestamp = waitForNextMillis(lastTimestamp)
        sequence = 0
        lastTimestamp = currentTimestamp
      }
    } else {
      sequence = 0
      lastTimestamp = currentTimestamp
    }

    val timestampPart = (currentTimestamp - epochMillis) shl TIMESTAMP_SHIFT
    val nodePart = (nodeId and NODE_MASK) shl NODE_SHIFT
    val seqPart = sequence and MAX_SEQUENCE

    return timestampPart or nodePart.toLong() or seqPart.toLong()
  }

  /**
   * Blocks until the clock leaves [previous] behind, so the sequence can start over.
   *
   * This used to throw instead, and the exception was worse than the wait in every way that matters.
   * 2048 ids in one millisecond is not an abuse case: one generator serves the whole zone, and
   * materialising a batch of entities - a chunk's worth of world objects, a spawner topping up a
   * pack, a player's whole view volume after a teleport - asks for hundreds at a time on a single
   * tick. Failing that means the caller is a `nextId()` deep inside a loop, and the throw ends that
   * system's work for the tick. So a legitimate burst became missing entities somewhere unrelated.
   *
   * The wait is bounded by construction: at worst it is the remainder of the current millisecond,
   * once per 2048 ids. A tick is fifty milliseconds.
   */
  private fun waitForNextMillis(previous: Long): Long {
    var now = clock()
    // Set back, the clock may need hours to get there.
    if (now < previous) return previous + 1

    while (now == previous) {
      Thread.onSpinWait()
      now = clock()
    }

    return maxOf(now, previous + 1)
  }

  companion object {
    private const val SEQUENCE_BITS = 11
    private const val NODE_BITS = 8
    private const val MAX_SEQUENCE = (1 shl SEQUENCE_BITS) - 1 // 2047
    private const val NODE_SHIFT = SEQUENCE_BITS
    private const val TIMESTAMP_SHIFT = SEQUENCE_BITS + NODE_BITS
    private const val NODE_MASK = (1 shl NODE_BITS) - 1

    /** The node that minted [id]. */
    fun nodeOf(id: EntityId): Int {
      return ((id shr NODE_SHIFT) and NODE_MASK.toLong()).toInt()
    }
  }
}
