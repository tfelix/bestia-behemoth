package net.bestia.zone.respawn

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** Where a fallen master gets up because it bound itself to its Order's temple, if anywhere. The faction slice answers it. */
fun interface TempleRespawnPoints {
  fun respawnPointFor(world: World, masterEntityId: EntityId): Vec3L?
}
