package net.bestia.zone.boot

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.config.ZoneConfig
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.item.persistence.ContainerSlotRepository
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Frees every item still promised to a trade of this node.
 *
 * This is the whole crash-recovery story for trading, and the reason offered items are marked in place
 * rather than moved into an escrow container: a trade lives only in memory, so a reservation of this node that
 * survives its restart belongs to a trade that no longer exists. The item never left its owner, so giving it back
 * is a single column update with nothing to reconcile.
 *
 * Another node's trades are still open while this one boots, so theirs are left alone. A trade id carries the
 * node that opened it.
 *
 * Ordered before masters can be spawned into the world so that no live inventory is ever built from a
 * container still hiding a stale reservation.
 */
@Component
@Order(106)
class TradeReservationCleanupBootRunner(
  private val containerSlots: ContainerSlotRepository,
  private val zone: ZoneConfig,
) : CommandLineRunner {

  @Transactional
  override fun run(vararg args: String?) {
    val ownTrades = containerSlots.findReservingTradeIds()
      .filter { SnowflakeEntityIdGenerator.nodeOf(it) == zone.shardId }
    if (ownTrades.isEmpty()) return

    val freed = containerSlots.clearTradeReservations(ownTrades)
    LOG.info { "Freed $freed item slot(s) left reserved by a trade that did not survive the last shutdown." }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
