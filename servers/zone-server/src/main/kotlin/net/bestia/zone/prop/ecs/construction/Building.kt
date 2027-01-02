package net.bestia.zone.prop.ecs.construction

import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.sync.DirtyableComponent
import net.bestia.zone.sync.Removable
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.util.EntityId

/**
 * This entity is working on a construction site.
 *
 * On the **worker** - a master or their bestia - rather than on the site, because it is the worker that can
 * walk away, die, or be told to stop, and because several of them may end up on one site.
 */
data class Building(val siteEntityId: EntityId) : DirtyableComponent(), Removable {

  override fun toEntityMessage(entityId: Long, removed: Boolean): EntitySMSG {
    return BuilderComponentSMSG(entityId, siteEntityId, removed)
  }

  override fun syncTargets(world: World, entityId: EntityId): SyncTargets {
    return SyncTargets.PublicInRange
  }
}
