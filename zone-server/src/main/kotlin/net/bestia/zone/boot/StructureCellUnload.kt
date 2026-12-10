package net.bestia.zone.boot

import net.bestia.zone.artificer.harvester.Harvesters
import net.bestia.zone.breeding.BreedingFarms
import net.bestia.zone.breeding.Incubators
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.crafting.station.StationWork
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.CellStore
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.chest.ChestStorages
import net.bestia.zone.structure.StructureCollision
import org.springframework.stereotype.Component

/**
 * The player structures of a cell leave together with every record kept under their id. A record left behind
 * would point at a structure that is "not loaded", which the systems that own those records read as gone.
 */
@Component
class StructureCellUnload(
  private val structures: PlayerStructureRegistry,
  private val chests: ChestStorages,
  private val farms: BreedingFarms,
  private val incubators: Incubators,
  private val harvesters: Harvesters,
  private val stationWork: StationWork,
  private val collision: StructureCollision,
  private val ownedCells: OwnedCells,
) : CellStore {

  override fun unload(cells: CellSet) {
    val leaving = structures.all().filter { ownedCells.owns(it.position, cells) }

    for (structure in leaving) {
      chests.forget(structure.id)
      farms.forget(structure.id)
      incubators.forget(structure.id)
      harvesters.forget(structure.id)
      stationWork.forget(structure.id)
      if (collision.isPiece(structure.kind)) collision.fall(structure.id)
    }
    structures.forget(leaving.map { it.id })
  }
}
