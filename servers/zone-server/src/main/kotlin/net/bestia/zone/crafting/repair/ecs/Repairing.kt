package net.bestia.zone.crafting.repair.ecs

import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.prop.ecs.construction.BuilderComponentSMSG
import net.bestia.zone.sync.DirtyableComponent
import net.bestia.zone.sync.Removable
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.util.EntityId

/** A master working on a damaged structure, as [net.bestia.zone.prop.ecs.construction.Building] is on a site. */
class Repairing(val targetEntityId: EntityId) : DirtyableComponent(), Removable {

  /** Health restored that has not added up to a whole point yet. */
  var pendingHp: Float = 0f

  override fun toEntityMessage(entityId: Long, removed: Boolean): EntitySMSG {
    return BuilderComponentSMSG(entityId, targetEntityId, removed)
  }

  override fun syncTargets(world: World, entityId: EntityId): SyncTargets {
    return SyncTargets.PublicInRange
  }
}
