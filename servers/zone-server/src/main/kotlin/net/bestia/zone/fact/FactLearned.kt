package net.bestia.zone.fact

import net.bestia.zone.cluster.ghost.ChangeForOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.util.EntityId

/** A fact a master of another node learned here. The database has it already. */
class FactLearned(val fact: FactRef) : ChangeForOwner {

  override fun applyTo(world: World, entityId: EntityId) {
    world.get(entityId, KnownFacts::class)?.add(fact)
  }
}
