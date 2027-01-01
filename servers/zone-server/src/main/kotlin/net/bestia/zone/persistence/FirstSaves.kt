package net.bestia.zone.persistence

import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit

/**
 * New entities that are saved soon instead of with the next turn of the sweep, which may be a whole interval away.
 * Not at once, so loot that is picked up right away never costs a write.
 */
@Component
class FirstSaves(
  private val nanoTime: () -> Long = System::nanoTime,
) {
  private val waiting = ConcurrentLinkedQueue<Waiting>()

  fun expect(id: EntityId) {
    waiting.add(Waiting(id, nanoTime()))
  }

  /** Hands out, once each, what has existed for [DELAY_SECONDS]. Some of it may be gone by now. */
  fun takeDue(): List<EntityId> {
    val now = nanoTime()
    val due = ArrayList<EntityId>()
    while (true) {
      val next = waiting.peek()?.takeIf { now - it.since >= DELAY_NANOS } ?: return due
      waiting.poll()
      due.add(next.id)
    }
  }

  private class Waiting(val id: EntityId, val since: Long)

  companion object {
    const val DELAY_SECONDS = 5L
    private val DELAY_NANOS = TimeUnit.SECONDS.toNanos(DELAY_SECONDS)
  }
}
