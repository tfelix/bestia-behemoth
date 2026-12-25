package net.bestia.zone.cluster.ghost

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.codec.ComponentCodec
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Ungrounded
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GhostMirrorTest {

  private val world = testWorld()
  private var nanos = 0L
  private val sut = GhostMirror(SimpleMeterRegistry()) { nanos }

  @Test
  fun `an entity another node shows stands here as its ghost, under its own id`() {
    sut.show(world, OWNER, imageOf(Position(10, 20, 3), Health(7, 9)))

    assertEquals(OWNER, world.get(BLOB, Ghost::class)?.ownerNodeId)
    assertEquals(20, world.get(BLOB, Position::class)?.y)
    assertEquals(7, world.get(BLOB, Health::class)?.current)
    assertFalse(world.has(BLOB, Ungrounded::class), "its owner puts it on the ground")
  }

  @Test
  fun `a later image moves the ghost and changes what it carries`() {
    sut.show(world, OWNER, imageOf(Position(10, 20, 3), Health(7, 9)))
    val standsAt = world.get(BLOB, Position::class)!!
    standsAt.clearMoved()

    sut.show(world, OWNER, imageOf(Position(11, 20, 3)))

    assertEquals(11, standsAt.x)
    assertTrue(standsAt.moved, "the area index must hear of the move")
    assertNull(world.get(BLOB, Health::class))
    assertTrue(world.isGhost(BLOB))
  }

  @Test
  fun `a ghost its owner takes back is gone without a trace of a death`() {
    sut.show(world, OWNER, imageOf(Position(10, 20, 3)))

    sut.drop(world, BLOB)

    assertFalse(world.isAlive(BLOB))
  }

  @Test
  fun `a ghost its owner is silent about is dropped, one it still tells of stays`() {
    sut.show(world, OWNER, imageOf(Position(10, 20, 3)))
    sut.show(world, OWNER, imageOf(Position(1, 1, 1), id = WOLF))

    nanos += GhostMirror.KEPT_NANOS - 1
    sut.show(world, OWNER, imageOf(Position(1, 1, 1), id = WOLF))
    nanos += 2
    sut.dropTheSilent(world)

    assertFalse(world.isAlive(BLOB))
    assertTrue(world.isAlive(WOLF))
  }

  @Test
  fun `the ghosts of a node that is gone are dropped, those of another node stay`() {
    sut.show(world, OWNER, imageOf(Position(10, 20, 3)))
    sut.show(world, OTHER_OWNER, imageOf(Position(1, 1, 1), id = WOLF))

    sut.dropAllOf(world, OWNER)

    assertFalse(world.isAlive(BLOB))
    assertTrue(world.isAlive(WOLF))
  }

  @Test
  fun `a ghost that something here destroyed stands again with the next image`() {
    sut.show(world, OWNER, imageOf(Position(10, 20, 3)))
    world.destroy(BLOB)

    sut.show(world, OWNER, imageOf(Position(11, 20, 3)))

    assertTrue(world.isGhost(BLOB))
    assertEquals(11, world.get(BLOB, Position::class)?.x)
  }

  @Test
  fun `an entity that lives here is not replaced by a copy of itself`() {
    world.createEntity(BLOB) { id -> add(id, Position(5, 5, 5)) }

    sut.show(world, OWNER, imageOf(Position(10, 20, 3)))
    sut.drop(world, BLOB)

    assertFalse(world.isGhost(BLOB))
    assertEquals(5, world.get(BLOB, Position::class)?.x)
  }

  private fun imageOf(vararg components: Component, id: Long = BLOB): GhostImage {
    return GhostImage(id, components.map(ComponentCodec::encode))
  }

  private companion object {
    const val OWNER = 32
    const val OTHER_OWNER = 33
    const val BLOB = 5001L
    const val WOLF = 5002L
  }
}
