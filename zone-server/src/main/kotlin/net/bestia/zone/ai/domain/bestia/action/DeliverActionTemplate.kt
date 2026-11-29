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
import net.bestia.zone.battle.ecs.status.LabourLedger
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.care.BagCare
import net.bestia.zone.item.care.CareItems
import net.bestia.zone.item.container.ItemHandover
import net.bestia.zone.item.ecs.ChestStorage
import net.bestia.zone.travel.JourneyService

/**
 * Carries its load to the end of its route and puts in all that fits, then takes food for the way back and what
 * the start of the route runs short of, grounding [BestiaDomain.Goals.DELIVER].
 */
class DeliverActionTemplate(
  private val locomotion: Locomotion,
  private val journeys: JourneyService?,
  private val work: Work,
) : ActionTemplate {
  override val id = "deliver"

  /** The collaborators of the exchange at the far end, bundled so the template stays short. */
  class Work(
    val care: BagCare,
    val handover: ItemHandover,
    val aoi: EntityAOIService,
    val news: BestiaNews,
    val identifierOf: (Long) -> String?,
    val labour: LabourLedger,
    val labourSecondsPerTile: Float,
  )

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()
    val to = state.get(BestiaDomain.TO_CHEST) ?: return emptyList()
    val from = state.get(BestiaDomain.FROM_CHEST) ?: return emptyList()

    return listOf(
      Action(
        name = "deliver(${to.structureId})",
        effects = listOf(Effects.set(BestiaDomain.CARGO_IN_BAG, false)),
        cost = { to.position.distance(position).toFloat() + 1f },
        behavior = {
          sequence {
            +CarrierWork.goTo(to, locomotion, journeys)
            +Unload(from, to, work)
            +Wait(LoadUpActionTemplate.EXCHANGE_SECONDS)
          }
        },
      )
    )
  }

  /** Once only: the sequence ticks it again during the pause. */
  private class Unload(private val from: JobChest, private val to: JobChest, private val work: Work) : BtNode {
    private var unloaded = false

    override fun tick(context: BtContext): Status {
      if (unloaded) return Status.SUCCESS

      val exchange = ChestExchange.open(context.world, work.aoi, context.entityId, to) ?: return Status.FAILURE
      val route = context.memory.get(BestiaDomain.ROUTE) ?: return Status.FAILURE
      val cargo = work.care.cargoOf(exchange.bag, route.carry).filter { it.itemId != route.keepItemId }
      val fits = ChestStorage.whatFits(exchange.contents, cargo)
      if (fits.isEmpty()) return Status.FAILURE

      val delivered = CarrierWork.put(context, work.handover, exchange, fits)
      work.labour.record(context.entityId, from.position.distance(to.position) * work.labourSecondsPerTile)
      tellDelivered(context, exchange.masterId, delivered)
      bringBack(context, exchange)

      unloaded = true
      return Status.SUCCESS
    }

    /** Food for its own way back, and what the start of the route keeps short of. */
    private fun bringBack(context: BtContext, exchange: ChestExchange) {
      val items = context.memory.get(BestiaDomain.CARE_ITEMS) ?: CareItems()
      val foodCarried = work.care.suppliesFor(exchange.bag, BagCare.Need.STAMINA, items).sumOf { it.amount }
      val food = work.care.suppliesFor(exchange.contents, BagCare.Need.STAMINA, items)
      CarrierWork.take(context, work.handover, exchange, food, FOOD_FOR_THE_WAY - foodCarried)

      val kept = context.memory.get(BestiaDomain.ROUTE)?.keepItemId ?: return
      val short = context.memory.get(BestiaDomain.KEEP_SHORT) ?: return
      CarrierWork.take(context, work.handover, exchange, exchange.contents.getItems().filter { it.itemId == kept }, short)
    }

    private fun tellDelivered(context: BtContext, masterId: Long, delivered: Map<Long, Int>) {
      val playerBestiaId = context.world.get(context.entityId, OwnedBestia::class)?.playerBestiaId ?: return
      val items = delivered.mapNotNull { (itemId, amount) -> work.identifierOf(itemId)?.let { it to amount } }.toMap()
      if (items.isEmpty()) return

      work.news.tell(
        BestiaHappened(this, masterId, playerBestiaId, BestiaHappened.Kind.DELIVERED, items = items, place = to.placeName)
      )
    }

    override fun toString(): String = "Unload(${to.structureId})"
  }

  private companion object {
    /** A few meals for the way back: enough for a long route, little enough to leave the rest. */
    const val FOOD_FOR_THE_WAY = 3
  }
}
