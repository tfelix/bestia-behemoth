package net.bestia.zone.blackboard

import net.bestia.zone.cluster.OwnedCells
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** Raises every quest board: the ones players built, and one beside each start town's market hall. After the towns (113). */
@Component
@Order(115)
class BlackboardBootRunner(
  private val boards: Blackboards,
  private val startTownBoards: StartTownBoardLoader,
  private val offers: BlackboardOffers,
  private val world: World,
  private val ownedCells: OwnedCells,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    val built = boards.built()
    built.forEach { boards.raise(world, it.position, it.id) }

    startTownBoards.read(ownedCells.current()).into(world)
    offers.refresh()

    LOG.info { "Raised ${built.size} built blackboards and the ones in the start towns" }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
