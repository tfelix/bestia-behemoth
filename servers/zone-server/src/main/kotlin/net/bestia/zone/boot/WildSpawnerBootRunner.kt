package net.bestia.zone.boot

import net.bestia.zone.cluster.OwnedCells
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.spawn.ecs.SpawnerCellIndex
import net.bestia.zone.spawn.ecs.WildDens
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Places every wild den the generator produced into the ECS world.
 *
 * Ordered after the mob importer (`@Order(102)`) because [WildSpawnerService] joins each den against the
 * bestia catalogue, and after the world loader for the obvious reason. Before
 * [EntityLoaderBootRunner] (`@Order(110)`) so a den is never mistaken for a persisted entity.
 */
@Component
@Order(105)
class WildSpawnerBootRunner(
  private val wildDens: WildDens,
  private val cellIndex: SpawnerCellIndex,
  private val world: World,
  private val ownedCells: OwnedCells,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    wildDens.read(ownedCells.current()).into(world)
    if (cellIndex.size == 0) LOG.warn { "No wild dens placed - the wilderness will be empty" }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
