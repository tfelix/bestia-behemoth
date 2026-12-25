package net.bestia.zone.ecs.core

/**
 * A component whose arrival on an entity leaves work to do there: [companion] marks that work and is added with it.
 * So no spawner can forget the marker, and the system that does the work visits only who still needs it.
 *
 * Replacing the component brings nothing, and neither does a [Ghost]: the node that simulates it does the work.
 */
interface BringsAlong {
  val companion: Component
}
