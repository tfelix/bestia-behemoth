package net.bestia.zone.respawn

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** Where a fallen master gets up because its guild is the heir of an old house, if anywhere. Questgen answers it. */
fun interface HouseRespawnPoints {
  fun respawnPointFor(world: World, masterEntityId: EntityId): Vec3L?
}
