package net.bestia.zone.stronghold

import net.bestia.zone.cluster.CellLoader
import net.bestia.worldgen.stronghold.EmpyriteSeed
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.CellStore
import net.bestia.zone.persistence.Rehydration
import org.springframework.stereotype.Component

/**
 * What stands on the Empyrite seeds of cells: a sprout on a free seed, or the Empyrite with its steward and
 * watchers. None of these is a saved entity. A site under construction comes with its structure.
 */
@Component
class StrongholdCells(
  private val seeds: EmpyriteSeedRegistry,
  private val strongholds: StrongholdRegistry,
  private val spots: SeedSpots,
  private val sprouts: EmpyriteSeedSprouts,
  private val empyrites: Empyrites,
  private val stewards: Stewards,
  private val watchers: Watchers,
) : CellLoader, CellStore {

  /** The seeds are asked on the tick: which are awake changes there. */
  override fun read(cells: CellSet): Rehydration {
    return Rehydration { world ->
      val here = seedsIn(cells)
      val ranks = here.mapTo(HashSet()) { it.rank }

      empyrites.raiseAll(world) { it.rank in ranks }
      stewards.raiseAll(world) { it.rank in ranks }
      watchers.raiseAll(world) { it.rank in ranks }
      here.filter { strongholds.on(it.rank) == null }.forEach { sprouts.raise(world, it) }
    }
  }

  /** The entities left with the cell. What points at them by rank must go too, or it blocks their return. */
  override fun unload(cells: CellSet) {
    for (seed in seedsIn(cells)) {
      sprouts.forget(seed.rank)
      watchers.forget(seed.rank)
    }
  }

  private fun seedsIn(cells: CellSet): List<EmpyriteSeed> {
    return seeds.awake().filter { spots.standsIn(it, cells) }
  }
}
