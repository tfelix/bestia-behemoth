package net.bestia.zone.battle

import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.testWorld
import kotlin.test.Test
import kotlin.test.assertEquals

class OwedManaTest {

  private val world = testWorld()
  private val sut = OwedMana()

  @Test
  fun `mana for a ghost does not change the copy and arrives on the entity at its own node`() {
    val ghost = world.createEntity { id ->
      add(id, Ghost(ownerNodeId = 32))
      add(id, Mana(20, 50))
    }
    val entity = world.createEntity { id -> add(id, Mana(20, 50)) }

    ManaChange.change(world, ghost, -5)
    ManaChange.change(world, entity, 1)
    val taken = mutableListOf<ByteArray>()
    sut.take(world) { _, _, payload -> taken += payload }

    assertEquals(20, world.get(ghost, Mana::class)?.current)
    assertEquals(21, world.get(entity, Mana::class)?.current)

    sut.give(world, entity, taken.single())

    assertEquals(16, world.get(entity, Mana::class)?.current)
  }
}
