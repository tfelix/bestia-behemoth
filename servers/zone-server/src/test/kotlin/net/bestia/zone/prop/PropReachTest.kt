package net.bestia.zone.prop

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PropReachTest {

  private val world = testWorld()
  private val sut = PropReach(mockk { every { config.voxelSize } returns 1.0 })
  private val chest = prop(halfLengthDm = 0)

  @Test
  fun `three tiles are in reach, four are not`() {
    assertTrue(sut.within(world, actorAt(3, 0, 0), chest))
    assertFalse(sut.within(world, actorAt(4, 0, 0), chest))
  }

  @Test
  fun `a long prop is reached from its walls`() {
    assertTrue(sut.within(world, actorAt(10, 0, 0), prop(halfLengthDm = 80)))
  }

  @Test
  fun `standing on the ground above a chest does not reach it`() {
    assertFalse(sut.within(world, actorAt(0, 0, 10), chest))
  }

  @Test
  fun `a structure that is an ordinary entity is reached from its position`() {
    val stall = world.createEntity { id -> add(id, Position(0, 0, 0)) }

    assertTrue(sut.within(world, actorAt(2, 0, 0), stall))
    assertFalse(sut.within(world, actorAt(9, 0, 0), stall))
  }

  @Test
  fun `whoever is nowhere reaches nothing`() {
    assertFalse(sut.within(world, world.createEntity { }, chest))
  }

  private fun prop(halfLengthDm: Int): EntityId {
    return world.createEntity { id ->
      add(id, PropPose(Vec3L(0, 0, 0), yaw = 0f))
      add(id, StaticVisual(StaticEntityKind.HEIR_CHEST, variant = 0, heightDm = 10, halfLengthDm = halfLengthDm))
    }
  }

  private fun actorAt(x: Long, y: Long, z: Long): EntityId {
    return world.createEntity { id -> add(id, Position(x, y, z)) }
  }
}
