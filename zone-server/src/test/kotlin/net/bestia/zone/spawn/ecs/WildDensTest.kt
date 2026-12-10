package net.bestia.zone.spawn.ecs

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals

class WildDensTest {

  private val cell = CellSet.Of(setOf(0))
  private val world = testWorld()
  private val index = SpawnerCellIndex()
  private val service = mockk<WildSpawnerService> {
    every { dens } returns listOf(den(featureId = 1L, at = HERE), den(featureId = 2L, at = THERE))
  }
  private val ownedCells = mockk<OwnedCells> {
    every { owns(HERE, cell) } returns true
    every { owns(THERE, cell) } returns false
  }
  private val sut = WildDens(service, index, ownedCells)

  @Test
  fun `only the dens of the cells are placed`() {
    sut.read(cell).into(world)

    assertEquals(listOf(1L), placedDens())
    assertEquals(1, densNear(HERE).size)
    assertEquals(0, densNear(THERE).size)
  }

  @Test
  fun `a cell that is unloaded and loaded again has its dens once`() {
    sut.read(cell).into(world)

    DenResidents(index).takeOut(world) { it == HERE }.forEach(world::evict)
    sut.read(cell).into(world)

    assertEquals(listOf(1L), placedDens())
    assertEquals(1, densNear(HERE).size)
  }

  private fun placedDens(): List<Long> {
    val found = ArrayList<Long>()
    world.each(Spawner::class) { _, den -> found.add(den.identity.featureId) }

    return found
  }

  private fun densNear(at: Vec3L): Set<EntityId> {
    val found = HashSet<EntityId>()
    index.collectNear(at, found)

    return found
  }

  private fun den(featureId: Long, at: Vec3L): WildSpawnerService.Den {
    return WildSpawnerService.Den(
      identity = DenIdentity(featureId, worldId = 1L, worldVersion = 1L),
      bestiaId = 1L, position = at, pack = 2, range = 4, activationRange = 32,
    )
  }

  private companion object {
    val HERE = Vec3L(10, 10, 0)
    val THERE = Vec3L(5_000, 10, 0)
  }
}
