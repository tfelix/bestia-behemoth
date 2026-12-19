package net.bestia.zone.worldevent.creature

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import kotlin.reflect.KClass

/** Carries out one kind of order of [EventOrders], on the node that simulates the creature or owns the ground. */
interface EventOrderHandler<T : Any> {

  val takes: KClass<T>

  /**
   * On the tick, and at most once per order.
   *
   * @param creature alive and simulated here, or null for an order about ground
   */
  fun carryOut(world: World, creature: EntityId?, order: T)
}
