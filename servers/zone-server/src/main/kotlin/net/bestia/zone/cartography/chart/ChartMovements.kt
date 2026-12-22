package net.bestia.zone.cartography.chart

import net.bestia.zone.item.container.ItemCopiesMovedEvent
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/** Turns every way a chart enters or leaves a master's bags into a [ChartsChangedEvent]. */
@Component
class ChartMovements(
  private val templates: ItemTemplateRegistry,
  private val events: ApplicationEventPublisher,
) {

  @EventListener
  fun onItemCopiesMoved(event: ItemCopiesMovedEvent) {
    val chartItemId = templates.idOf(ChartService.CHART_IDENTIFIER) ?: return
    if (chartItemId in event.itemIds) events.publishEvent(ChartsChangedEvent(this, event.masterId))
  }
}
