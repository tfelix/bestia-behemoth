package net.bestia.zone.prop

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Ungrounded
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.PropVitality
import net.bestia.zone.entity.ecs.StaticSync
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.persistence.DivergenceState

/**
 * Promotion: turning a static prop into an attackable entity the first time something targets or damages it.
 */
class PropPromotionServiceTest {

  private fun noDivergence(): WorldObjectDivergenceRegistry = mockk { every { of(any()) } returns null }

  private fun propEntity(world: World, propId: Long = 1L, maxHp: Int = 50): EntityId =
    world.createEntity { id ->
      add(id, PropPose(Vec3L(1, 2, 3), 0f))
      add(id, PropVitality(maxHp))
      add(id, WorldObjectIdentity(propId, latticeVersion = 1L))
      add(id, StaticSync)
    }

  @Test
  fun `a scar the mana left cannot be broken`() {
    val world = testWorld()
    val service = PropPromotionService(noDivergence())
    val scar = propEntity(world, propId = 0L)
    world.add(scar, StaticVisual(StaticEntityKind.OMEN_STONE_RING, variant = 0, heightDm = 20))

    assertFalse(service.promoteIfNeeded(world, scar, Vec3L(1, 2, 3), REACH))
    assertFalse(world.has(scar, Health::class))
  }

  /** A prop's entity id can name a tree anywhere in the world, and each promotion makes a full entity. */
  @Test
  fun `a prop out of the actor's reach is not promoted`() {
    val world = testWorld()
    val service = PropPromotionService(noDivergence())
    val id = propEntity(world)

    assertFalse(service.promoteIfNeeded(world, id, Vec3L(1 + REACH + 1, 2, 3), REACH))

    assertFalse(world.has(id, Position::class))
  }

  @Test
  fun `promoting a pristine prop adds Position, Health and the shared baseline CombatStats`() {
    val world = testWorld()
    val service = PropPromotionService(noDivergence())
    val id = propEntity(world)

    assertTrue(service.promoteIfNeeded(world, id, NEXT_TO_PROP, REACH))

    assertEquals(Vec3L(1, 2, 3), world.get(id, Position::class)?.toVec3L())
    assertFalse(world.has(id, Ungrounded::class), "it stands where its pose says")
    assertEquals(50, world.get(id, Health::class)?.current)
    assertEquals(50, world.get(id, Health::class)?.max)
    assertSame(
      CombatValues.OBJECT_BASELINE,
      world.get(id, CombatStats::class)?.values,
      "a promoted prop needs CombatStats to fight at all"
    )
  }

  @Test
  fun `promoting an already-promoted prop leaves its Health alone`() {
    val world = testWorld()
    val service = PropPromotionService(noDivergence())
    val id = propEntity(world)

    service.promoteIfNeeded(world, id, NEXT_TO_PROP, REACH)
    world.get(id, Health::class)!!.current = 10 // simulate a hit already landed

    assertTrue(service.promoteIfNeeded(world, id, NEXT_TO_PROP, REACH), "an already-promoted prop must still resolve")
    assertEquals(10, world.get(id, Health::class)?.current, "a second promotion must not reset accumulated damage")
  }

  @Test
  fun `an entity with no WorldObjectIdentity is treated as already resolvable, not promoted`() {
    val world = testWorld()
    val service = PropPromotionService(noDivergence())
    val id = world.createEntity { }

    assertTrue(service.promoteIfNeeded(world, id, NEXT_TO_PROP, REACH), "an ordinary entity is not this service's concern")
    assertFalse(world.has(id, Position::class), "nothing should have been added to a non-prop entity")
  }

  @Test
  fun `a terminally diverged prop refuses promotion`() {
    val world = testWorld()
    val divergence: WorldObjectDivergenceRegistry = mockk {
      every { of(7L) } returns DivergenceEntry(StaticEntityKind.WOUND_SPIRE, DivergenceState.DEPLETED, null)
    }
    val service = PropPromotionService(divergence)
    val id = propEntity(world, propId = 7L)

    assertFalse(service.promoteIfNeeded(world, id, NEXT_TO_PROP, REACH), "a depleted prop must not stand back up")
    assertFalse(world.has(id, Position::class))
  }

  @Test
  fun `a stump refuses promotion`() {
    val world = testWorld()
    val service = PropPromotionService(standingAs(DivergenceState.STUMP))
    val id = propEntity(world, propId = 7L)

    assertFalse(service.promoteIfNeeded(world, id, NEXT_TO_PROP, REACH), "there is nothing left of it to fell")
  }

  @Test
  fun `a sapling growing back can be felled again`() {
    val world = testWorld()
    val service = PropPromotionService(standingAs(DivergenceState.SAPLING))
    val id = propEntity(world, propId = 7L)

    assertTrue(service.promoteIfNeeded(world, id, NEXT_TO_PROP, REACH))
    assertTrue(world.has(id, Position::class))
  }

  private fun standingAs(state: DivergenceState): WorldObjectDivergenceRegistry = mockk {
    every { of(7L) } returns DivergenceEntry(StaticEntityKind.TREE, state, java.time.Instant.now())
  }

  private companion object {
    val NEXT_TO_PROP = Vec3L(1, 2, 3)
    const val REACH = 10L
  }
}
