package net.bestia.zone.faction

import net.bestia.zone.cluster.ghost.ChangeForOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.util.EntityId

/** Rank points a master of another node gained here. */
class RankPointsGained(val points: Long) : ChangeForOwner {

  override fun applyTo(world: World, entityId: EntityId) {
    val membership = world.get(entityId, FactionMembership::class) ?: return
    if (membership.isSworn) world.add(entityId, membership.copy(rankPoints = membership.rankPoints + points))
  }
}
