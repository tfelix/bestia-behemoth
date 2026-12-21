package net.bestia.zone.cartography.chart

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.item.container.ItemInstanceDependents
import net.bestia.zone.item.persistence.ContainerSlotRepository
import net.bestia.zone.item.persistence.ItemInstanceRepository
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.world.WorldRecreatedEvent
import org.springframework.context.event.EventListener
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Replaces every chart with a fresh starter chart once a world is rebuilt, for either cause.
 *
 * [MapChartWipe] deleted the ground every chart covered, which leaves each chart item hollow: still in the bag,
 * charting nothing. Charts are the only source of map knowledge, so every master's map was fog from then on,
 * with nothing on the client to tell that apart from a map that failed to load.
 */
@Component
class ChartCarryOver(
  private val items: ItemRepository,
  private val instances: ItemInstanceRepository,
  private val slots: ContainerSlotRepository,
  private val instanceDependents: List<ItemInstanceDependents>,
  private val masters: MasterRepository,
  private val charts: ChartService,
) {

  @EventListener
  @Order(WorldRecreatedEvent.ListenerOrder.STARTER_CHARTS)
  @Transactional
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    val chartItem = items.findByIdentifier(ChartService.CHART_IDENTIFIER)
    if (chartItem == null) {
      LOG.error { "items.yml is missing '${ChartService.CHART_IDENTIFIER}'; nobody gets a chart of the new world" }
      return
    }

    // Every chart, wherever it is held: the wipe left none of them meaning anything.
    val hollow = instances.findIdsOf(chartItem)
    if (hollow.isNotEmpty()) {
      slots.deleteAllHolding(hollow)
      instanceDependents.forEach { it.deleteFor(hollow) }
      // Not a batch delete: that is a bulk query, and would run ahead of the dependents' deletes still queued.
      instances.deleteAllById(hollow)
    }

    var granted = 0
    for (master in masters.findAll()) {
      when (val result = charts.grantStarterChart(master.id, master.spawnPosition)) {
        is ChartService.Result.Ok -> granted++
        is ChartService.Result.Refused -> LOG.error {
          "Master ${master.id} could not be given a chart of the new world (${result.error}); their map will be blank"
        }
      }
    }

    LOG.warn {
      "World '${event.world.name}' was rebuilt: replaced ${hollow.size} chart(s) of the old world with a starter " +
          "chart for each of $granted master(s)"
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
