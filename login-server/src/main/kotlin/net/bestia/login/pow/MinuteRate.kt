package net.bestia.login.pow

import java.time.Instant
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * Counts events over the last minute in one-second slots. Its memory is fixed, whatever the event rate is, so a
 * flood cannot grow it.
 */
class MinuteRate {

  private val slots = AtomicReferenceArray<Slot>(SLOTS)

  fun record(now: Instant = Instant.now()) {
    val second = now.epochSecond
    val index = slotIndex(second)

    while (true) {
      val current = slots.get(index)
      val next = if (current != null && current.second == second) Slot(second, current.count + 1) else Slot(second, 1)

      if (slots.compareAndSet(index, current, next)) {
        return
      }
    }
  }

  fun perMinute(now: Instant = Instant.now()): Long {
    val oldestCounted = now.epochSecond - SLOTS + 1
    var total = 0L

    for (index in 0 until SLOTS) {
      val slot = slots.get(index) ?: continue

      if (slot.second in oldestCounted..now.epochSecond) {
        total += slot.count
      }
    }

    return total
  }

  private fun slotIndex(second: Long): Int {
    return Math.floorMod(second, SLOTS.toLong()).toInt()
  }

  private data class Slot(
    val second: Long,
    val count: Long
  )

  companion object {
    private const val SLOTS = 60
  }
}
