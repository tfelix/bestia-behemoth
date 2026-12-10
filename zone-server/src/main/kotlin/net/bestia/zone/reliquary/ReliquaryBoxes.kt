package net.bestia.zone.reliquary

import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.reliquary.ecs.Reliquary
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Component

/** The treasury box at the door of every temple. A box is no saved entity; what it holds is saved under its town. */
@Component
class ReliquaryBoxes(
  private val sites: SettlementSiteIndex,
  private val ownedCells: OwnedCells,
) : CellLoader {

  /** The towns that have a temple, and with it a box, on any node. */
  fun towns(): Set<Int> {
    return doors().keys
  }

  override fun read(cells: CellSet): Rehydration {
    val boxes = doors().mapValues { (_, door) -> Vec3L(door.x - BESIDE_THE_ENVOYS, door.y, door.z) }
      .filterValues { ownedCells.owns(it, cells) }

    return Rehydration { world -> boxes.forEach { (town, at) -> raise(world, town, at) } }
  }

  private fun doors(): Map<Int, Vec3L> {
    return sites.sitesOf(SettlementTier.entries.toSet())
      .mapNotNull { site -> site.buildingsOf(BuildingFunction.TEMPLE).firstOrNull()?.let { site.index to sites.doorstepOf(it) } }
      .toMap()
  }

  private fun raise(world: World, town: Int, at: Vec3L) {
    world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, EntityVisual(VisualKind.STRUCTURE, StaticEntityKind.RELIQUARY.ordinal.toLong()))
      add(id, Reliquary(town))
    }
  }

  private companion object {
    /** Envoys stand up to two units either side of the door; the box stands clear of them. */
    const val BESIDE_THE_ENVOYS = 4L
  }
}
