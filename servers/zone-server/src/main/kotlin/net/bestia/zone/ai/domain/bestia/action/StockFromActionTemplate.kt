package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.Wait
import net.bestia.zone.ai.bt.sequence
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.JobChest
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.item.container.ItemHandover
import net.bestia.zone.item.ecs.ChestStorage
import net.bestia.zone.travel.JourneyService

/**
 * Takes what it brought back for the start of its route there, as much as the start is short of, while no load
 * waits to give it a reason to go, grounding [BestiaDomain.Goals.STOCK_FROM].
 */
class StockFromActionTemplate(
  private val locomotion: Locomotion,
  private val journeys: JourneyService?,
  private val handover: ItemHandover,
  private val aoi: EntityAOIService,
) : ActionTemplate {
  override val id = "stockFrom"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()
    val from = state.get(BestiaDomain.FROM_CHEST) ?: return emptyList()

    return listOf(
      Action(
        name = "stockFrom(${from.structureId})",
        effects = listOf(Effects.set(BestiaDomain.KEEP_IN_BAG, false)),
        cost = { from.position.distance(position).toFloat() + 1f },
        behavior = {
          sequence {
            +CarrierWork.goTo(from, locomotion, journeys)
            +Stock(from, handover, aoi)
            +Wait(LoadUpActionTemplate.EXCHANGE_SECONDS)
          }
        },
      )
    )
  }

  private class Stock(private val from: JobChest, private val handover: ItemHandover, private val aoi: EntityAOIService) : BtNode {
    private var stocked = false

    override fun tick(context: BtContext): Status {
      if (stocked) return Status.SUCCESS

      val exchange = ChestExchange.open(context.world, aoi, context.entityId, from) ?: return Status.FAILURE
      val kept = context.memory.get(BestiaDomain.ROUTE)?.keepItemId ?: return Status.FAILURE
      val short = context.memory.get(BestiaDomain.KEEP_SHORT) ?: 0
      val fits = ChestStorage.whatFits(exchange.contents, exchange.bag.getItems().filter { it.itemId == kept && !it.equipped })
      if (fits.isEmpty() || short <= 0) return Status.FAILURE
      CarrierWork.put(context, handover, exchange, fits, short)

      stocked = true
      return Status.SUCCESS
    }

    override fun toString(): String = "Stock(${from.structureId})"
  }
}
