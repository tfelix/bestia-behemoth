package net.bestia.zone.ecs.core

import net.bestia.zone.util.EntityId
import java.util.concurrent.atomic.AtomicLong

/**
 * Deterministic, unbounded [EntityIdGenerator] for tests: hands out sequential ids from [start].
 * Unlike [SnowflakeEntityIdGenerator] it has no per-millisecond cap, so tests that create many
 * thousands of entities in a tight loop stay reliable, and the ids stay small and predictable.
 */
class SequentialEntityIdGenerator(start: Long = 1L) : EntityIdGenerator {
  private val next = AtomicLong(start)
  override fun nextId(): EntityId = next.getAndIncrement()
}

/** Builds an [EcsWorld] wired for tests: sequential entity ids, plus the given [systems] and wave mode. */
fun testWorld(
  parallelSystems: Boolean = false,
  systems: Iterable<System> = emptyList(),
): EcsWorld = EcsWorld(
  parallelSystems = parallelSystems,
  idGenerator = SequentialEntityIdGenerator(),
  systems = systems,
  undeclaredAccess = UndeclaredAccess.FAIL,
)

/**
 * Runs [action] as the tick thread, then serves the scopes other threads ask for until [isDone]. For code that hands
 * work to an `AsyncJobExecutor`: off the tick thread the world answers only through a [WorldView].
 */
fun EcsWorld.asTickThread(isDone: () -> Boolean, action: () -> Unit) {
  bindTickThread()
  try {
    action()
    val giveUpAt = java.lang.System.nanoTime() + SERVE_NANOS
    while (!isDone() && java.lang.System.nanoTime() < giveUpAt) {
      runPostedUntil(java.lang.System.nanoTime() + SERVE_STEP_NANOS)
    }
  } finally {
    unbindTickThread()
  }
}

private const val SERVE_NANOS = 5_000_000_000L
private const val SERVE_STEP_NANOS = 10_000_000L
