package net.bestia.zone.entity.observe

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * Hears every master killed while it carried the Dishonored or the Thief mark. The honor code decides who the
 * killer is and that the victim was marked; listeners, like bounties, only act on it. On the tick.
 */
interface OutlawKillObserver {

  val reads: ComponentClassSet

  fun onOutlawKilled(world: World, killerMasterEntityId: EntityId, victimMasterEntityId: EntityId)
}
