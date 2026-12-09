package net.bestia.zone.world.stream

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.AccountId

/**
 * Where each connected account looks from. The chunk stream follows these and does not look for the player
 * itself, so a node can stream to a client whose entity another node simulates.
 */
interface StreamAnchors {

  val reads: ComponentClassSet

  /** One position per account that is in the world. Called on the tick. */
  fun positions(world: World): Map<AccountId, Vec3L>
}
