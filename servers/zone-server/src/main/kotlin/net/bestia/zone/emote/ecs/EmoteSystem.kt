package net.bestia.zone.emote.ecs

import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.battle.ecs.skill.Crafting
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.Emoting
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component as SpringComponent

/**
 * Ends emotes: a once emote when its hold runs out, and any emote once the entity walks, casts, crafts or dies.
 *
 * Walking and a hit already end it inline where they happen - [net.bestia.zone.control.net.MoveEntityHandler] and
 * [net.bestia.zone.battle.ecs.damage.ReceivedDamageSystem] - so the player sees it on that tick. This is what catches
 * everything else: a path the AI starts for a bestia, a cast from the hotbar, a death from something that is not
 * damage.
 */
@SpringComponent
class EmoteSystem : System {
  override val phase = Phase.STATUS

  override val reads: ComponentClassSet = setOf(Path::class, Casting::class, Crafting::class, Dead::class)
  override val writes: ComponentClassSet = setOf(Animation::class, Emoting::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(Emoting::class, Animation::class).each { id ->
      val animation = get<Animation>()

      if (animation.isEmoting && (isInterrupted(world, id) || isOver(animation, deltaTime))) {
        animation.endEmote()
      }

      if (!animation.isEmoting) world.remove(id, Emoting::class)
    }
  }

  private fun isInterrupted(world: World, id: EntityId): Boolean {
    return world.has(id, Path::class) || world.has(id, Casting::class) ||
      world.has(id, Crafting::class) || world.has(id, Dead::class)
  }

  private fun isOver(animation: Animation, deltaTime: Float): Boolean {
    if (animation.currentAnimation.lasts) return false

    animation.emoteSecondsLeft -= deltaTime
    return animation.emoteSecondsLeft <= 0f
  }
}
