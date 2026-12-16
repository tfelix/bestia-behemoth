package net.bestia.zone.battle

import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.testWorld
import kotlin.test.Test
import kotlin.test.assertEquals

class OwedHealTest {

  private val world = testWorld()
  private val sut = OwedHeal()

  @Test
  fun `a heal on a ghost does not change the copy and arrives on the entity at its own node`() {
    val ghost = world.createEntity { id ->
      add(id, Ghost(OWNER))
      add(id, Health(2, 10))
    }
    val entity = world.createEntity { id -> add(id, Health(2, 10)) }

    val expected = Healing.heal(world, ghost, 5)
    val taken = mutableListOf<Triple<Long, Int, ByteArray>>()
    sut.take(world) { id, ownerNodeId, payload -> taken += Triple(id, ownerNodeId, payload) }

    assertEquals(5, expected)
    assertEquals(2, world.get(ghost, Health::class)?.current)
    assertEquals(listOf(ghost to OWNER), taken.map { it.first to it.second })

    sut.give(world, entity, taken.single().third)

    assertEquals(7, world.get(entity, Health::class)?.current)
  }

  @Test
  fun `a heal is taken once`() {
    val ghost = world.createEntity { id ->
      add(id, Ghost(OWNER))
      add(id, Health(2, 10))
    }
    Healing.heal(world, ghost, 5)
    var taken = 0

    sut.take(world) { _, _, _ -> taken++ }
    sut.take(world) { _, _, _ -> taken++ }

    assertEquals(1, taken)
  }

  private companion object {
    const val OWNER = 32
  }
}
