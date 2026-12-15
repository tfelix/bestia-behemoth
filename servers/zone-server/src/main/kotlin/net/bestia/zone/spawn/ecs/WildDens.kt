package net.bestia.zone.spawn.ecs

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.Rehydration
import org.springframework.stereotype.Component

/**
 * Places the wild dens the generator produced. A den is a function of the world seed and is never saved, so
 * the same cells must not be read twice without an unload between: that would double their dens.
 */
@Component
class WildDens(
  private val wildSpawnerService: WildSpawnerService,
  private val cellIndex: SpawnerCellIndex,
  private val ownedCells: OwnedCells,
) : CellLoader {

  override fun read(cells: CellSet): Rehydration {
    val dens = wildSpawnerService.dens.filter { ownedCells.owns(it.position, cells) }

    return Rehydration { world -> place(world, dens) }
  }

  /** Every den starts dormant: `SpawnerSystem` finds it through the index and wakes it near a player. */
  private fun place(world: World, dens: List<WildSpawnerService.Den>) {
    for (den in dens) {
      val id = world.createEntity { id ->
        add(
          id,
          Spawner(
            identity = den.identity,
            bestiaId = den.bestiaId,
            maxSpawnCount = den.pack,
            position = den.position,
            range = den.range,
            activationRange = den.activationRange,
            respawnSeconds = den.respawnSeconds,
          )
        )
      }
      cellIndex.add(id, den.position)
    }

    LOG.info { "Placed ${dens.size} dormant wild den(s), ${cellIndex.size} indexed" }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
