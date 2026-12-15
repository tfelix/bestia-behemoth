package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.MoveTo
import net.bestia.zone.ai.bt.leaves.TravelTo
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.domain.bestia.JobChest
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.container.ItemHandover
import net.bestia.zone.item.ecs.CarryCheck
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.travel.JourneyService

/** What a carrier's three actions share: getting to a chest however far it is, and taking piles out of one. */
object CarrierWork {

  /** Beyond this a walk is a journey, along the roads a traveller takes. */
  const val WALK_TILES = 32L

  /** Walks to [chest], or travels most of the way first when it is far and journeys can be had. */
  fun goTo(chest: JobChest, locomotion: Locomotion, journeys: JourneyService?): BtNode {
    return GoTo(chest.position, locomotion, journeys)
  }

  /** As [goTo], to any spot an exchange happens at, such as a guild steward. */
  fun goTo(spot: Vec3L, locomotion: Locomotion, journeys: JourneyService?): BtNode {
    return GoTo(spot, locomotion, journeys)
  }

  /** Hands [piles] from the chest into the bag, as much of each as still fits, up to [wanted] in all. @return taken */
  fun take(context: BtContext, handover: ItemHandover, exchange: ChestExchange, piles: List<Inventory.Item>, wanted: Int): Int {
    var left = wanted
    for (pile in piles) {
      if (left <= 0) break
      val amount = fittingAmount(context, pile, minOf(left, pile.amount))
      if (amount <= 0) continue

      if (handover.hand(context.world, exchange.masterId, exchange.chest, exchange.bestia, pile.playerItemId, amount)) {
        left -= amount
      }
    }

    return wanted - left
  }

  /** Hands [piles] from the bag into the chest, up to [limit] in all. @return item id to amount handed */
  fun put(
    context: BtContext,
    handover: ItemHandover,
    exchange: ChestExchange,
    piles: List<Inventory.Item>,
    limit: Int = Int.MAX_VALUE,
  ): Map<Long, Int> {
    val handed = HashMap<Long, Int>()
    var left = limit
    for (pile in piles) {
      if (left <= 0) break
      // Read before handing: handing a whole pile over empties it.
      val itemId = pile.itemId
      val amount = minOf(left, pile.amount)
      if (handover.hand(context.world, exchange.masterId, exchange.bestia, exchange.chest, pile.playerItemId, amount)) {
        handed.merge(itemId, amount, Int::plus)
        left -= amount
      }
    }

    return handed
  }

  private fun fittingAmount(context: BtContext, pile: Inventory.Item, wanted: Int): Int {
    if (pile.weight <= 0) return wanted

    return (wanted downTo 1).firstOrNull { CarryCheck.fits(context.world, context.entityId, pile.weight * it) } ?: 0
  }

  /** Decides on its first tick, from where the carrier stands then rather than where the plan thought it was. */
  private class GoTo(
    private val spot: Vec3L,
    private val locomotion: Locomotion,
    private val journeys: JourneyService?,
  ) : BtNode {
    private var travel: BtNode? = null
    private var walk: BtNode = MoveTo(spot, locomotion, arrivalRadius = ChestExchange.REACH)

    override fun tick(context: BtContext): Status {
      if (travel == null && journeys != null && isFar(context)) travel = TravelTo(spot, journeys)
      travel?.let { leg ->
        when (leg.tick(context)) {
          Status.RUNNING -> return Status.RUNNING
          // The journey ends on the road beside the chest, or not at all: walking is what is left either way.
          else -> travel = DONE
        }
      }

      return walk.tick(context)
    }

    private fun isFar(context: BtContext): Boolean {
      val at = context.world.get(context.entityId, Position::class)?.toVec3L() ?: return false
      return at.distance(spot) > WALK_TILES
    }

    override fun toString(): String = "GoTo($spot)"
  }

  /** A finished leg, so [GoTo] does not start the journey again. */
  private object DONE : BtNode {
    override fun tick(context: BtContext): Status {
      return Status.SUCCESS
    }
  }
}
