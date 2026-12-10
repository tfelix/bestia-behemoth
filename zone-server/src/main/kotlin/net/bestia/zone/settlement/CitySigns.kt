package net.bestia.zone.settlement

import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.Rehydration
import org.springframework.stereotype.Component

/** Raises the signs of the standing player towns. A town is known on every node; its sign stands on one. */
@Component
class CitySigns(
  private val registry: TownRegistry,
  private val towns: TownService,
  private val ownedCells: OwnedCells,
) : CellLoader {

  /** The towns are asked on the tick: the registry is changed there. */
  override fun read(cells: CellSet): Rehydration {
    return Rehydration { world ->
      registry.all().filter { it.isStanding && ownedCells.owns(it.sign, cells) }.forEach { towns.raiseSign(world, it) }
    }
  }
}
