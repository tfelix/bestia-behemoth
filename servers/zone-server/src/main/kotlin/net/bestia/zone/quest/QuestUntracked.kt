package net.bestia.zone.quest

import net.bestia.zone.cluster.ghost.ChangeForOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.quest.ecs.ActiveQuests
import net.bestia.zone.util.EntityId

/** A quest the live quest log of a master of another node follows no more. */
class QuestUntracked(val questId: Long) : ChangeForOwner {

  override fun applyTo(world: World, entityId: EntityId) {
    world.get(entityId, ActiveQuests::class)?.untrack(questId)
  }
}
