package net.bestia.zone.battle.attack

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * Told when a weapon blow misses its target, inside the deferred block that lands it, so structural changes apply
 * at once. Slices above battle react to a dodge through this, like a Riftstep blinking its wearer away.
 */
fun interface Dodges {
  fun dodged(world: World, targetId: EntityId, attackerId: EntityId)
}
