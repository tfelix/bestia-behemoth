package net.bestia.zone.quest

import net.bestia.zone.cluster.ghost.ChangeForOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.quest.ecs.ActiveQuests
import net.bestia.zone.quest.ecs.TrackedObjectives
import net.bestia.zone.util.EntityId

/** Objectives the live quest log of a master of another node now follows. */
class QuestTracked(val tracked: TrackedObjectives) : ChangeForOwner {

  override fun applyTo(world: World, entityId: EntityId) {
    world.get(entityId, ActiveQuests::class)?.track(tracked)
  }
}
