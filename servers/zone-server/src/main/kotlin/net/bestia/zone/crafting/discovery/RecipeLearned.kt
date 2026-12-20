package net.bestia.zone.crafting.discovery

import net.bestia.zone.cluster.ghost.ChangeForOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import net.bestia.zone.crafting.ecs.KnownRecipes

/** A recipe a master of another node learned here. The database has it already. */
class RecipeLearned(val recipeId: Long) : ChangeForOwner {

  override fun applyTo(world: World, entityId: EntityId) {
    world.get(entityId, KnownRecipes::class)?.learn(recipeId)
  }
}
