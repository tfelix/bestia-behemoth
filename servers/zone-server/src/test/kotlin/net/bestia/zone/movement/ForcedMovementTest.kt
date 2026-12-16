package net.bestia.zone.movement

import kotlin.test.assertTrue
import net.bestia.zone.cluster.ghost.OwedMove
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.navigation.local.LocalWalkQuery
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ForcedMovementTest {

  /** Flat ground with a wall on one column. */
  private class WallAt(private val wallX: Long) : LocalWalkQuery {
    override fun canStep(from: Vec3L, to: Vec3L): Boolean {
      return to.x != wallX
    }

    override fun surfaceAt(position: Vec3L): Long {
      return 0
    }

    override fun isResident(position: Vec3L): Boolean {
      return true
    }
  }

  private val world = testWorld()

  @Test
  fun `a dash stops next to its target`() {
    val id = world.createEntity { id -> add(id, Position(0, 0, 0)) }

    val moved = ForcedMovement(WallAt(wallX = 99)).towards(world, id, Vec3L(5, 0, 0), maxTiles = 10, keepDistance = 1)

    assertEquals(4, moved)
    assertEquals(Vec3L(4, 0, 0), world.getOrThrow(id, Position::class).toVec3L())
  }

  @Test
  fun `a knockback stops at a wall and ends the walk under way`() {
    val id = world.createEntity { id ->
      add(id, Position(0, 0, 0))
      add(id, Path(mutableListOf(Vec3L(1, 0, 0))))
    }

    val moved = ForcedMovement(WallAt(wallX = 3)).awayFrom(world, id, Vec3L(-1, 0, 0), tiles = 3)

    assertEquals(2, moved)
    assertEquals(Vec3L(2, 0, 0), world.getOrThrow(id, Position::class).toVec3L())
    assertFalse(world.has(id, Path::class))
  }

  @Test
  fun `a push on the copy of another node's entity is left for that node, which moves the entity`() {
    val sut = ForcedMovement(WallAt(wallX = 99))
    val ghost = world.createEntity { id ->
      add(id, Position(0, 0, 0))
      add(id, Ghost(ownerNodeId = 32))
    }
    val entity = world.createEntity { id -> add(id, Position(0, 0, 0)) }

    val expected = sut.awayFrom(world, ghost, Vec3L(-1, 0, 0), tiles = 3)

    assertEquals(3, expected)
    assertEquals(Vec3L(0, 0, 0), world.getOrThrow(ghost, Position::class).toVec3L())

    val push = world.takeOwed(MoveDue::class).single()
    OwedMove(sut).give(world, entity, OwedMove.encode(push.due))

    assertEquals(32, push.ownerNodeId)
    assertEquals(Vec3L(3, 0, 0), world.getOrThrow(entity, Position::class).toVec3L())
  }

  @Test
  fun `a blink of a ghost is left for its node too`() {
    val sut = ForcedMovement(WallAt(wallX = 99))
    val ghost = world.createEntity { id ->
      add(id, Position(0, 0, 0))
      add(id, Ghost(ownerNodeId = 32))
    }

    assertTrue(sut.blinkTo(world, ghost, Vec3L(7, 7, 0)))

    assertEquals(Vec3L(0, 0, 0), world.getOrThrow(ghost, Position::class).toVec3L())
    assertEquals(MoveDue(Vec3L(7, 7, 0), 0, 0, isBlink = true), OwedMove.decode(OwedMove.encode(world.takeOwed(MoveDue::class).single().due)))
  }
}
