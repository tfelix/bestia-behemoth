package net.bestia.zone.prop.bed

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.battle.ecs.skill.Crafting
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.entity.ecs.Emoting
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.prop.PropReach
import net.bestia.zone.script.EntityScript
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A click lays the body down in the bed, and a second one gets it up. Whatever ends an emote gets it up as well. */
@Component
class BedScript(
  private val propReach: PropReach,
) : EntityScript {

  override fun onInteract(world: World, actorId: EntityId, entityId: EntityId): OpError? {
    val animation = world.get(actorId, Animation::class) ?: return null

    if (animation.onEntityId == entityId) {
      animation.endEmote()
      return null
    }

    if (!propReach.within(world, actorId, entityId)) {
      return OpError.TALK_OUT_OF_RANGE
    }

    if (world.has(actorId, Path::class) || world.has(actorId, Casting::class) || world.has(actorId, Crafting::class)) {
      return OpError.EMOTE_NOT_NOW
    }

    Emoting.startEmote(world, actorId, Animation.AnimationKind.LIE, onEntityId = entityId)
    return null
  }
}
