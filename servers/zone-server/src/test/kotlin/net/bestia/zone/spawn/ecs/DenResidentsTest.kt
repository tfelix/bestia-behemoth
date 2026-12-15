package net.bestia.zone.spawn.ecs

import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals

class DenResidentsTest {

  private val world = testWorld()
  private val index = SpawnerCellIndex()
  private val sut = DenResidents(index)

  @Test
  fun `the dens of a place are named and can no longer be found near it`() {
    val leaving = den(featureId = 1L, at = HERE)
    val staying = den(featureId = 2L, at = THERE)

    val taken = sut.takeOut(world) { it == HERE }

    assertEquals(listOf(leaving), taken)
    assertEquals(emptySet(), densNear(HERE))
    assertEquals(setOf(staying), densNear(THERE))
  }

  private fun den(featureId: Long, at: Vec3L): EntityId {
    val id = world.createEntity { id ->
      add(id, Spawner(identity = DenIdentity(featureId, worldId = 1L, worldVersion = 1L), bestiaId = 1L, position = at, range = 4))
    }
    index.add(id, at)

    return id
  }

  private fun densNear(at: Vec3L): Set<EntityId> {
    val found = HashSet<EntityId>()
    index.collectNear(at, found)

    return found
  }

  private companion object {
    val HERE = Vec3L(10, 10, 0)
    val THERE = Vec3L(5_000, 10, 0)
  }
}
