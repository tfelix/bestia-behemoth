package net.bestia.zone.doomsday.destroyer

import net.bestia.zone.doomsday.destroyer.DestroyerTowns.Target
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldevent.creature.EventOrderHandler
import net.bestia.zone.worldevent.creature.EventOrders
import org.springframework.stereotype.Component

/** Razes a town on the node that simulates it: only there its buildings and its sign stand in the world. */
@Component
class TownRazing(
  private val towns: DestroyerTowns,
) : EventOrderHandler<TownRazing.Raze> {

  class Raze(val town: Target)

  override val takes = Raze::class

  override fun carryOut(world: World, creature: EntityId?, order: Raze) {
    towns.raze(world, order.town)
  }

  companion object {
    fun raze(orders: EventOrders, towns: DestroyerTowns, world: World, town: Target) {
      val at = towns.groundAt(town)
      if (at == null) {
        towns.raze(world, town)
      } else {
        orders.toGround(world, at, Raze(town))
      }
    }
  }
}
