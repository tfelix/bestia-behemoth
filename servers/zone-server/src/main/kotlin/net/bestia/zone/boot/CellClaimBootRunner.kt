package net.bestia.zone.boot

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Settles which cells this node simulates. After [WorldGenerationBootRunner], which makes the cell grid known,
 * and before every runner that loads what stands in the node's cells.
 */
@Component
@Order(2)
class CellClaimBootRunner(
  private val table: CellTable,
  private val owned: OwnedCells,
  private val worldCells: WorldCells,
  private val config: ClusterConfig,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    if (!config.nodeRegistration) return

    val mine = table.claimAtBoot(worldCells.count)
    owned.take(mine, worldCells.count)
    LOG.info { "This node simulates ${mine.size} of ${worldCells.count} cells" }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
