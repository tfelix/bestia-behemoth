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
import net.bestia.zone.item.care.BagCare
import net.bestia.zone.item.container.ItemHandover
import net.bestia.zone.travel.JourneyService

/**
 * Goes to the start of its route, puts down what it brought back for that chest, and takes as much cargo as it can
 * carry, grounding [BestiaDomain.Goals.LOAD_UP].
 */
class LoadUpActionTemplate(
  private val locomotion: Locomotion,
  private val journeys: JourneyService?,
  private val care: BagCare,
  private val handover: ItemHandover,
  private val aoi: EntityAOIService,
) : ActionTemplate {
  override val id = "loadUp"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()
    val from = state.get(BestiaDomain.FROM_CHEST) ?: return emptyList()

    return listOf(
      Action(
        name = "loadUp(${from.structureId})",
        effects = listOf(Effects.set(BestiaDomain.CARGO_IN_BAG, true), Effects.set(BestiaDomain.KEEP_IN_BAG, false)),
        cost = { from.position.distance(position).toFloat() + 1f },
        behavior = {
          sequence {
            +CarrierWork.goTo(from, locomotion, journeys)
            +Load(from, care, handover, aoi)
            +Wait(EXCHANGE_SECONDS)
          }
        },
      )
    )
  }

  /** Once only: the sequence ticks it again during the pause. */
  private class Load(
    private val from: JobChest,
    private val care: BagCare,
    private val handover: ItemHandover,
    private val aoi: EntityAOIService,
  ) : BtNode {
    private var loaded = false

    override fun tick(context: BtContext): Status {
      if (loaded) return Status.SUCCESS

      val exchange = ChestExchange.open(context.world, aoi, context.entityId, from) ?: return Status.FAILURE
      val route = context.memory.get(BestiaDomain.ROUTE) ?: return Status.FAILURE
      route.keepItemId?.let { kept ->
        val short = context.memory.get(BestiaDomain.KEEP_SHORT) ?: 0
        CarrierWork.put(context, handover, exchange, exchange.bag.getItems().filter { it.itemId == kept && !it.equipped }, short)
      }

      val cargo = care.cargoOf(exchange.contents, route.carry).filter { it.itemId != route.keepItemId }
      if (CarrierWork.take(context, handover, exchange, cargo, Int.MAX_VALUE) == 0) return Status.FAILURE

      loaded = true
      return Status.SUCCESS
    }

    override fun toString(): String = "Load(${from.structureId})"
  }

  companion object {
    const val EXCHANGE_SECONDS = 1f
  }
}
