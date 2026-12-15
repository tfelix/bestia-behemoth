package net.bestia.zone.postal.office.upgrade

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.util.EntityId

/** Somebody working on a post office's next level, as [net.bestia.zone.crafting.repair.ecs.Repairing] does on a repair. */
class Upgrading(val officeEntityId: EntityId) : Component {

  /** Work done since the progress was last stored. */
  var unstoredSeconds: Float = 0f
}
