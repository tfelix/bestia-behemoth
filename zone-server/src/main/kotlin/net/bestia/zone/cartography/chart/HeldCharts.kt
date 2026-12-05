package net.bestia.zone.cartography.chart

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.MasterPresenceChangedEvent
import net.bestia.zone.util.EntityId
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import java.util.concurrent.ConcurrentHashMap

/**
 * What the charts in a played master's bag show, readable on the tick without the database.
 *
 * A chart's ground never changes once written (see [ChartService]), so each chart is loaded once by its instance
 * id and kept while its master is played. Which charts count is read from the live [Inventory] every time, so a
 * chart dropped, sold or looted stops counting at once. A chart that arrived by a way that publishes no
 * [ChartsChangedEvent], such as a trade, is loaded the first time it is asked about, and counts from then on.
 */
@Service
class HeldCharts(
  private val charts: ChartService,
  private val templates: ItemTemplateRegistry,
  private val asyncJobs: AsyncJobExecutor,
) {

  private val byMaster = ConcurrentHashMap<Long, ConcurrentHashMap<Long, Coverage>>()

  /**
   * Whether a chart in the bag of the master [masterEntityId] shows the spot, in world metres. Read-only, on the
   * tick. A chart not loaded yet does not count; asking starts its load.
   */
  fun isCharted(world: World, masterEntityId: EntityId, masterId: Long, xMetres: Double, yMetres: Double): Boolean {
    val chartItemId = templates.idOf(ChartService.CHART_IDENTIFIER) ?: return false
    val held = world.get(masterEntityId, Inventory::class)?.getItems()
      ?.filter { it.itemId == chartItemId && it.uniqueId != 0L }
      ?.map { it.uniqueId }
      .orEmpty()
    val loaded = byMaster[masterId]

    if (held.any { loaded?.containsKey(it) != true }) load(masterId)

    return held.any { loaded?.get(it)?.contains(xMetres, yMetres) == true }
  }

  @EventListener
  fun onPresenceChanged(event: MasterPresenceChangedEvent) {
    if (event.online) load(event.masterId) else byMaster.remove(event.masterId)
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onChartsChanged(event: ChartsChangedEvent) {
    load(event.masterId)
  }

  private fun load(masterId: Long) {
    asyncJobs.submit(KEY_PREFIX + masterId) {
      try {
        byMaster[masterId] = ConcurrentHashMap(charts.heldCoverages(masterId))
      } catch (e: Exception) {
        LOG.warn(e) { "Could not load the charts of master $masterId" }
      }
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** Its own queue per master, so a load waits behind no chart write of the same master. */
    const val KEY_PREFIX = "held-charts:"
  }
}
