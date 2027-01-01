package net.bestia.zone.ai.bt.leaves

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.GroundTrample
import net.bestia.zone.movement.ecs.MoveSystem
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.navigation.NavigationConfig
import net.bestia.zone.navigation.NavigationService
import net.bestia.zone.navigation.TestNavigation
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PursueTest {

  private val ground = TestNavigation.flatGround()
  private val world: EcsWorld = testWorld(systems = listOf(MoveSystem({ 0L }, GroundTrample.NONE, ground)))
  private val hunter = walkerAt(Vec3L(0, 0, 0))
  private val prey = walkerAt(Vec3L(8, 0, 0))

  @Test
  fun `closes on a target that keeps walking away, without standing still on the way`() {
    val leaf = pursue(TestNavigation.service(ground))
    world.add(prey, Path((1L..12L).map { Vec3L(8 + it, 0, 0) }.toMutableList()))

    val standing = ticksStandingUntilReached(leaf)

    assertEquals(0, standing)
    assertTrue(distance() <= REACH)
  }

  @Test
  fun `a busy tick shortens the way ahead but does not stop the chase`() {
    val spent = NavigationConfig(localExpansionsPerTick = 0)
    val leaf = pursue(TestNavigation.service(ground, config = spent))

    assertEquals(0, ticksStandingUntilReached(leaf))
  }

  @Test
  fun `fails once the target is gone`() {
    val leaf = pursue(TestNavigation.service(ground))
    world.destroy(prey)

    assertEquals(Status.FAILURE, leaf.tick(context()))
    assertFalse(world.has(hunter, Path::class))
  }

  private fun ticksStandingUntilReached(leaf: Pursue): Int {
    var standing = 0
    repeat(MAX_TICKS) {
      if (leaf.tick(context()) == Status.SUCCESS) return standing
      if (!world.has(hunter, Path::class)) standing++
      world.tick(DELTA)
    }

    error("Still ${distance()} tiles away after $MAX_TICKS ticks")
  }

  private fun distance(): Long {
    return positionOf(hunter).distance(positionOf(prey))
  }

  private fun positionOf(id: EntityId): Vec3L {
    return world.getOrThrow(id, Position::class).toVec3L()
  }

  private fun walkerAt(at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, Speed())
    }
  }

  private fun pursue(navigation: NavigationService): Pursue {
    return Pursue(prey, REACH, Locomotion(navigation))
  }

  private fun context(): BtContext {
    return BtContext(
      world = world,
      entityId = hunter,
      memory = Blackboard(),
      state = WorldState.EMPTY,
      deltaTime = DELTA,
      currentTick = world.tickCount,
      tickRate = 20,
    )
  }

  private companion object {
    const val DELTA = 0.05f
    const val REACH = 2L
    const val MAX_TICKS = 600
  }
}
