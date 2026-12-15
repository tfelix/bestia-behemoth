package net.bestia.zone.boot

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import net.bestia.zone.artificer.harvester.Harvesters
import net.bestia.zone.blackboard.Blackboards
import net.bestia.zone.breeding.BreedingFarms
import net.bestia.zone.breeding.Incubators
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.faction.temple.TempleSites
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.prop.ConstructionSiteSpawner
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.chest.ChestStorages
import net.bestia.zone.stronghold.EmpyriteSites
import net.bestia.zone.structure.StructureCollision
import kotlin.test.Test

class StructureCellLoadTest {

  private val cells = CellSet.Of(setOf(0))
  private val world = testWorld()

  private val chest = structure(1L, StaticEntityKind.CHEST)
  private val wall = structure(2L, StaticEntityKind.STRUCTURE_WALL)
  private val site = structure(3L, StaticEntityKind.CHEST, underConstruction = true)
  private val board = structure(4L, StaticEntityKind.BLACKBOARD)
  private val saved = listOf(chest, wall, site, board).map { PlayerStructureRegistry.Saved(0, 0, it) }
  private val contents = mapOf(1L to mockk<Inventory>())

  private val structures = mockk<PlayerStructureRegistry>(relaxed = true) { every { readWithin(cells) } returns saved }
  private val chests = mockk<ChestStorages>(relaxed = true) { every { read(listOf(1L, 3L)) } returns contents }
  private val farmRecords = mockk<Rehydration>(relaxed = true)
  private val farms = mockk<BreedingFarms> { every { read(any()) } returns farmRecords }
  private val incubators = mockk<Incubators> { every { read(any()) } returns Rehydration.NOTHING }
  private val harvesters = mockk<Harvesters> { every { read(any()) } returns Rehydration.NOTHING }
  private val collision = mockk<StructureCollision>(relaxed = true) {
    every { isPiece(any()) } answers { firstArg<StaticEntityKind>() == StaticEntityKind.STRUCTURE_WALL }
  }
  private val constructionSites = mockk<ConstructionSiteSpawner>(relaxed = true)
  private val boards = mockk<Blackboards>(relaxed = true)
  private val empyriteSites = mockk<EmpyriteSites>(relaxed = true)
  private val templeSites = mockk<TempleSites>(relaxed = true)

  private val sut = StructureCellLoad(
    structures, chests, farms, incubators, harvesters, collision, constructionSites, boards, empyriteSites, templeSites
  )

  @Test
  fun `reading a cell changes nothing until the result is put into the world`() {
    sut.read(cells)

    verify(exactly = 0) { structures.take(any()) }
    verify(exactly = 0) { chests.take(any()) }
  }

  @Test
  fun `the structures come with their records, then what stands on them`() {
    sut.read(cells).into(world)

    verifyOrder {
      structures.take(saved)
      chests.take(contents)
      farmRecords.into(world)
      collision.standAll(match { pieces -> pieces.map { it.pieceId } == listOf(2L) })
      constructionSites.spawn(world, site)
      boards.raise(world, any(), 4L)
      empyriteSites.restoreOwners(world)
      templeSites.restoreOwners(world)
    }
    verify(exactly = 1) { constructionSites.spawn(any(), any()) }
    verify(exactly = 1) { boards.raise(any(), any(), any()) }
  }

  private fun structure(id: Long, kind: StaticEntityKind, underConstruction: Boolean = false): StructureEntry {
    return mockk {
      every { this@mockk.id } returns id
      every { this@mockk.kind } returns kind
      every { isUnderConstruction } returns underConstruction
      every { position } returns Vec3L(10, 10, 0)
      every { yaw } returns 0f
    }
  }
}
