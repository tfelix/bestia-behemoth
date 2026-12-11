package net.bestia.zone.boot

import net.bestia.zone.artificer.harvester.Harvesters
import net.bestia.zone.blackboard.Blackboards
import net.bestia.zone.breeding.BreedingFarms
import net.bestia.zone.breeding.Incubators
import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.faction.temple.TempleSites
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.prop.ConstructionSiteSpawner
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.chest.ChestStorages
import net.bestia.zone.stronghold.EmpyriteSites
import net.bestia.zone.structure.StructureCollision
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * The player structures of cells come with every record kept under their id, as they left in
 * [StructureCellUnload]. In one place, because the records must be there before a system asks for them.
 */
@Component
class StructureCellLoad(
  private val structures: PlayerStructureRegistry,
  private val chests: ChestStorages,
  private val farms: BreedingFarms,
  private val incubators: Incubators,
  private val harvesters: Harvesters,
  private val collision: StructureCollision,
  private val constructionSites: ConstructionSiteSpawner,
  private val boards: Blackboards,
  private val empyriteSites: EmpyriteSites,
  private val templeSites: TempleSites,
) : CellLoader {

  /** In a transaction: the slots of a chest's container are read lazily. */
  @Transactional(readOnly = true)
  override fun read(cells: CellSet): Rehydration {
    val saved = structures.readWithin(cells)
    val entries = saved.map { it.entry }
    val ids = entries.map { it.id }
    val contents = chests.read(entries.filter { it.kind == StaticEntityKind.CHEST }.map { it.id })
    val records = listOf(farms.read(ids), incubators.read(ids), harvesters.read(ids))

    return Rehydration { world ->
      structures.take(saved)
      chests.take(contents)
      records.forEach { it.into(world) }
      stand(world, entries)
    }
  }

  /** What a boot does after the structures are loaded, for these structures only. */
  private fun stand(world: World, entries: List<StructureEntry>) {
    collision.standAll(
      entries.filter { collision.isPiece(it.kind) }.map { StructureCollision.Standing(it.id, it.kind, it.position, it.yaw) }
    )
    entries.filter { it.isUnderConstruction }.forEach { constructionSites.spawn(world, it) }
    entries.filter { it.kind == StaticEntityKind.BLACKBOARD && !it.isUnderConstruction }
      .forEach { boards.raise(world, it.position, it.id) }

    // A site's guild or Order is not part of the structure row. Both find their sites by structure id.
    empyriteSites.restoreOwners(world)
    templeSites.restoreOwners(world)
  }
}
