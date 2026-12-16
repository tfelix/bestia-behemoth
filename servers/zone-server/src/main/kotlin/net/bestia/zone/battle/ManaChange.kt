package net.bestia.zone.battle

import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Where one entity changes the mana of another, so that a change to a ghost goes to the entity's own node. */
object ManaChange {

  fun change(world: World, targetId: EntityId, delta: Int) {
    val mana = world.get(targetId, Mana::class) ?: return

    if (world.isGhost(targetId)) {
      world.oweToOwner(targetId, ManaDue(delta))
      return
    }

    mana.current += delta
  }
}
