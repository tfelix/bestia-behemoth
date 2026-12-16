package net.bestia.zone.battle.ecs.exp

import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.testWorld
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OwedExpTest {

  private val world = testWorld()
  private val sut = OwedExp()

  @Test
  fun `experience granted to a ghost is taken off it and arrives on the entity as granted`() {
    val ghost = world.createEntity { id ->
      add(id, Ghost(OWNER))
      add(id, GainExp(40))
    }
    val own = world.createEntity { id -> add(id, GainExp(7)) }
    val taken = mutableListOf<Triple<Long, Int, ByteArray>>()

    sut.take(world) { id, ownerNodeId, payload -> taken += Triple(id, ownerNodeId, payload) }

    assertEquals(listOf(ghost to OWNER), taken.map { it.first to it.second })
    assertNull(world.get(ghost, GainExp::class))
    assertEquals(7, world.get(own, GainExp::class)?.value, "what an entity of this node gained stays here")

    sut.give(world, own, taken.single().third)

    assertEquals(47, world.get(own, GainExp::class)?.value)
  }

  private companion object {
    const val OWNER = 32
  }
}
