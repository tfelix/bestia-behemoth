package net.bestia.zone.ecs.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

private class CompA : Component
private class CompB : Component
private class CompC : Component

private class CountingSystem(
  override val schedule: Schedule,
  override val reads: Set<kotlin.reflect.KClass<out Component>> = emptySet(),
  override val writes: Set<kotlin.reflect.KClass<out Component>> = emptySet(),
) : System {
  override val phase = Phase.UPKEEP
  var runs = 0

  /** Every delta this system was handed, summed - the quantity a decay or countdown integrates over. */
  var totalDelta = 0f

  override fun update(world: World, deltaTime: Float) {
    runs++
    totalDelta += deltaTime
  }
}

class SystemSchedulerTest {

  @Test
  fun `EveryTick runs each tick, EveryTicks and EverySeconds respect cadence`() {
    val everyTick = CountingSystem(Schedule.EveryTick)
    val everyThird = CountingSystem(Schedule.EveryTicks(3))
    val everySecond = CountingSystem(Schedule.EverySeconds(1.0f))
    val world = testWorld(systems = listOf(everyTick, everyThird, everySecond))

    // 6 ticks of 0.5s each = 3.0s total
    repeat(6) { world.tick(0.5f) }

    assertEquals(6, everyTick.runs)
    assertEquals(2, everyThird.runs, "every 3rd of 6 ticks")
    assertEquals(3, everySecond.runs, "every 1.0s over 3.0s")
  }

  @Test
  fun `an offset moves a paced system off the tick of the others, and keeps its period`() {
    val plain = CountingSystem(Schedule.EverySeconds(0.25f))
    val offset = CountingSystem(Schedule.EverySeconds(0.25f, offsetSeconds = 0.1f))
    val world = testWorld(systems = listOf(plain, offset))

    repeat(200) {
      val before = plain.runs to offset.runs
      world.tick(0.05f)
      assertTrue(plain.runs == before.first || offset.runs == before.second, "both ran on tick $it")
    }

    // One less than 10 s hold is possible: the first period starts late, and rounding may cost a tick.
    assertTrue(offset.runs in 38..40, "ran ${offset.runs} times")
    assertEquals(10.0f, offset.totalDelta, 0.4f)
  }

  @Test
  fun `upkeep systems of one period run on different ticks and none waits longer than its period`() {
    val systems = List(20) { CountingSystem(Schedule.EverySeconds(1f)) }
    val scheduler = SystemScheduler(spreadsUpkeep = true)
    scheduler.registerAll(systems)
    val world = testWorld()

    val runsPerTick = List(20) {
      val before = systems.sumOf { it.runs }
      scheduler.tick(world, 0.05f)
      systems.sumOf { it.runs } - before
    }

    assertTrue(runsPerTick.max() <= 3, "the runs fell on few ticks: $runsPerTick")
    repeat(200) { scheduler.tick(world, 0.05f) }
    assertTrue(systems.all { it.runs in 10..12 }, "each runs once a second: ${systems.map { it.runs }}")
    assertTrue(systems.all { it.totalDelta <= 11.01f }, "no system is told of time that did not pass")
  }

  @Test
  fun `the deltas handed to a paced system add up to the time that actually passed`() {
    // 0.1 does not divide 0.25, so every firing carries a remainder into the next period - which is exactly
    // the case that used to be counted twice. A system integrating over these deltas (a countdown, a decay,
    // an unload delay) would have run 10% fast, and only for schedules whose period is not a tick multiple.
    val paced = CountingSystem(Schedule.EverySeconds(0.25f))
    val everyTick = CountingSystem(Schedule.EveryTick)
    val world = testWorld(systems = listOf(paced, everyTick))

    repeat(100) { world.tick(0.1f) }

    assertEquals(10.0f, everyTick.totalDelta, 0.01f)
    // Tolerance of one period, because whatever has accumulated since the last firing has not been
    // reported yet; the point is that it cannot exceed the elapsed time.
    assertEquals(10.0f, paced.totalDelta, 0.25f)
  }

  @Test
  fun `a tick longer than the period does not leave a system firing on every tick afterwards`() {
    // A lag spike. Subtracting a single period would leave the accumulator still over the threshold, so the
    // entry would consider itself behind on every subsequent tick and never catch up - a paced system
    // silently promoted to EveryTick for the rest of the process.
    val paced = CountingSystem(Schedule.EverySeconds(0.25f))
    val world = testWorld(systems = listOf(paced))

    world.tick(2.0f)
    assertEquals(1, paced.runs, "the overdue tick itself should fire once")

    repeat(20) { world.tick(0.05f) }

    assertEquals(5, paced.runs, "1.0s at 0.25s cadence is four more firings, not one per tick")
  }

  @Test
  fun `non-conflicting systems share a wave, conflicting ones are serialised`() {
    // writes A, writes B, reads A (conflicts with writer of A)
    val world = testWorld(
      systems = listOf(
        CountingSystem(Schedule.EveryTick, writes = setOf(CompA::class)),
        CountingSystem(Schedule.EveryTick, writes = setOf(CompB::class)),
        CountingSystem(Schedule.EveryTick, reads = setOf(CompA::class)),
      )
    )
    // wave 0: {writes A, writes B} (disjoint) ; wave 1: {reads A} (conflicts with writes A)
    assertEquals(2, world.waveCount)
  }

  @Test
  fun `fully independent systems collapse into a single wave`() {
    val world = testWorld(
      systems = listOf(
        CountingSystem(Schedule.EveryTick, writes = setOf(CompA::class)),
        CountingSystem(Schedule.EveryTick, writes = setOf(CompB::class)),
        CountingSystem(Schedule.EveryTick, writes = setOf(CompC::class)),
      )
    )
    assertEquals(1, world.waveCount)
  }

  @Test
  fun `parallel execution produces the same counts as sequential`() {
    val a = CountingSystem(Schedule.EveryTick, writes = setOf(CompA::class))
    val b = CountingSystem(Schedule.EveryTick, writes = setOf(CompB::class))
    val world = testWorld(parallelSystems = true, systems = listOf(a, b))

    repeat(10) { world.tick(0.1f) }

    assertEquals(10, a.runs)
    assertEquals(10, b.runs)
    assertTrue(world.waveCount == 1)
  }

  @Test
  fun `a throwing system does not stop the systems after it`() {
    val failing = FailingSystem { error("boom") }
    val after = CountingSystem(Schedule.EveryTick)
    val world = testWorld(systems = listOf(failing, after))

    world.tick(0.05f)

    assertEquals(1, after.runs)
  }

  @Test
  fun `an Error such as TODO is contained like an exception`() {
    val failing = FailingSystem { TODO("not built yet") }
    val after = CountingSystem(Schedule.EveryTick)
    val world = testWorld(systems = listOf(failing, after))

    world.tick(0.05f)

    assertEquals(1, after.runs)
  }

  @Test
  fun `a system that failed too often runs again after its pause`() {
    var isBroken = true
    val failing = FailingSystem { if (isBroken) error("boom") }
    val world = testWorld(systems = listOf(failing))
    repeat(SystemScheduler.MAX_CONSECUTIVE_FAILURES) { world.tick(0.05f) }

    isBroken = false
    world.tick(SystemScheduler.PAUSE_SECONDS / 2)
    assertEquals(SystemScheduler.MAX_CONSECUTIVE_FAILURES, failing.attempts)
    world.tick(SystemScheduler.PAUSE_SECONDS / 2)

    assertEquals(SystemScheduler.MAX_CONSECUTIVE_FAILURES + 1, failing.attempts)
    assertFalse(world.systemStats().single().disabled)
  }

  @Test
  fun `a system that keeps failing is switched off`() {
    val failing = FailingSystem { error("boom") }
    val world = testWorld(systems = listOf(failing))

    repeat(SystemScheduler.MAX_CONSECUTIVE_FAILURES + 3) { world.tick(0.05f) }

    assertEquals(SystemScheduler.MAX_CONSECUTIVE_FAILURES, failing.attempts)
  }

  @Test
  fun `each system keeps its runs, time and failures`() {
    val counting = CountingSystem(Schedule.EveryTick)
    val failing = FailingSystem { error("boom") }
    val world = testWorld(systems = listOf(counting, failing))

    repeat(SystemScheduler.MAX_CONSECUTIVE_FAILURES + 2) { world.tick(0.05f) }

    val stats = world.systemStats().associateBy { it.name }
    val counted = stats.getValue("CountingSystem")
    assertEquals(SystemScheduler.MAX_CONSECUTIVE_FAILURES + 2L, counted.runs)
    assertTrue(counted.totalNanos > 0)
    assertEquals(0L, counted.failures)

    val failed = stats.getValue("FailingSystem")
    assertEquals(SystemScheduler.MAX_CONSECUTIVE_FAILURES.toLong(), failed.runs)
    assertEquals(SystemScheduler.MAX_CONSECUTIVE_FAILURES.toLong(), failed.failures)
    assertTrue(failed.disabled)
  }

  @Test
  fun `one success resets the failure count`() {
    var tick = 0
    // Fails on every tick but every fourth, so it never reaches five failures in a row.
    val flaky = FailingSystem { if (++tick % 4 != 0) error("flaky") }
    val world = testWorld(systems = listOf(flaky))

    repeat(20) { world.tick(0.05f) }

    assertEquals(20, flaky.attempts)
  }

  @Test
  fun `a failure inside a parallel wave is contained`() {
    val failing = FailingSystem(writes = setOf(CompA::class)) { error("boom") }
    val sibling = CountingSystem(Schedule.EveryTick, writes = setOf(CompB::class))
    val world = testWorld(parallelSystems = true, systems = listOf(failing, sibling))

    repeat(3) { world.tick(0.05f) }

    assertEquals(3, sibling.runs)
  }

  @Test
  fun `systems of a parallel wave may use the world's accessors while it is owned`() {
    val reads = AtomicInteger()
    val reader = object : System {
      override val phase = Phase.UPKEEP
      override val reads = setOf(CompA::class)
      override val writes = setOf(CompB::class)
      override fun update(world: World, deltaTime: Float) {
        world.query(CompA::class).each { id -> if (world.has(id, CompA::class)) reads.incrementAndGet() }
      }
    }
    val sibling = CountingSystem(Schedule.EveryTick, writes = setOf(CompC::class))
    val world = testWorld(parallelSystems = true, systems = listOf(reader, sibling))
    world.add(world.createEntity { }, CompA())

    // Owned, as it is once the engine runs; a wave's threads must not need a lease from the waiting owner.
    world.bindTickThread()
    try {
      world.tick(0.05f)
    } finally {
      world.unbindTickThread()
    }

    assertEquals(1, reads.get())
    assertEquals(1, sibling.runs)
  }
}

private class FailingSystem(
  override val writes: Set<kotlin.reflect.KClass<out Component>> = emptySet(),
  private val body: () -> Unit,
) : System {
  override val phase = Phase.UPKEEP
  var attempts = 0

  override fun update(world: World, deltaTime: Float) {
    attempts++
    body()
  }
}
