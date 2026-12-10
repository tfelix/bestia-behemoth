package net.bestia.zone.boot

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.artificer.harvester.Harvesters
import net.bestia.zone.breeding.BreedingFarms
import net.bestia.zone.breeding.Incubators
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.crafting.station.StationWork
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.chest.ChestStorages
import net.bestia.zone.structure.StructureCollision
import kotlin.test.Test

class StructureCellUnloadTest {

  private val cells = CellSet.Of(setOf(0))
  private val leaving = structure(1L, StaticEntityKind.CHEST, HERE)
  private val wall = structure(2L, StaticEntityKind.STRUCTURE_WALL, HERE)
  private val staying = structure(3L, StaticEntityKind.CHEST, THERE)

  private val structures = mockk<PlayerStructureRegistry>(relaxed = true) {
    every { all() } returns listOf(leaving, wall, staying)
  }
  private val chests = mockk<ChestStorages>(relaxed = true)
  private val farms = mockk<BreedingFarms>(relaxed = true)
  private val incubators = mockk<Incubators>(relaxed = true)
  private val harvesters = mockk<Harvesters>(relaxed = true)
  private val stationWork = mockk<StationWork>(relaxed = true)
  private val collision = mockk<StructureCollision>(relaxed = true) {
    every { isPiece(StaticEntityKind.CHEST) } returns false
    every { isPiece(StaticEntityKind.STRUCTURE_WALL) } returns true
  }
  private val ownedCells = mockk<OwnedCells> {
    every { owns(HERE, cells) } returns true
    every { owns(THERE, cells) } returns false
  }

  private val sut = StructureCellUnload(structures, chests, farms, incubators, harvesters, stationWork, collision, ownedCells)

  @Test
  fun `the structures of the cell leave with every record kept under their id`() {
    sut.unload(cells)

    verify { structures.forget(listOf(1L, 2L)) }
    for (id in listOf(1L, 2L)) {
      verify { chests.forget(id) }
      verify { farms.forget(id) }
      verify { incubators.forget(id) }
      verify { harvesters.forget(id) }
      verify { stationWork.forget(id) }
    }
    verify(exactly = 0) { chests.forget(3L) }
  }

  @Test
  fun `a building piece of the cell stops blocking, and no row is deleted`() {
    sut.unload(cells)

    verify { collision.fall(2L) }
    verify(exactly = 0) { collision.fall(1L) }
    verify(exactly = 0) { structures.remove(any(), any(), any()) }
    verify(exactly = 0) { farms.remove(any()) }
    verify(exactly = 0) { incubators.remove(any()) }
    verify(exactly = 0) { harvesters.remove(any()) }
  }

  private fun structure(id: Long, kind: StaticEntityKind, at: Vec3L): StructureEntry {
    return mockk {
      every { this@mockk.id } returns id
      every { this@mockk.kind } returns kind
      every { position } returns at
    }
  }

  private companion object {
    val HERE = Vec3L(10, 10, 0)
    val THERE = Vec3L(5_000, 10, 0)
  }
}
