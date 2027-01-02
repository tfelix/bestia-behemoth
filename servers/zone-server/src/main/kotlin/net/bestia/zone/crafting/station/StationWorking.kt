package net.bestia.zone.crafting.station

import net.bestia.protocol.CastingComponentSmsgProto.CastWork
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.sync.DirtyableComponent
import net.bestia.zone.sync.Removable
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.util.EntityId

/**
 * This entity gets on with the queue of the station at [station]. Unlike a `WorkAssignment` it goes whenever the queue
 * pauses, because it is only there to be seen.
 */
data class StationWorking(val work: CastWork, val station: Vec3L) : DirtyableComponent(), Removable {

  override fun toEntityMessage(entityId: Long, removed: Boolean): EntitySMSG {
    return StationWorkComponentSMSG(entityId, work, station, removed)
  }

  override fun syncTargets(world: World, entityId: EntityId): SyncTargets {
    return SyncTargets.PublicInRange
  }
}
