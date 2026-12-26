package net.bestia.zone.entity.ecs

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * On an entity while it shows a gesture, so that [net.bestia.zone.emote.ecs.EmoteSystem] visits only these. It comes
 * with the pose from here, and the system takes it off whoever ended the pose.
 */
data object Emoting : Component {

  /** Both writes [Animation] and this. Without an [Animation] the entity has no pose to show, and nothing happens. */
  fun startPickUp(world: World, entityId: EntityId) {
    start(world, entityId) { it.startPickUp() }
  }

  fun startEmote(world: World, entityId: EntityId, kind: Animation.AnimationKind, onEntityId: EntityId? = null) {
    start(world, entityId) { it.startEmote(kind, onEntityId) }
  }

  private fun start(world: World, entityId: EntityId, pose: (Animation) -> Unit) {
    val animation = world.get(entityId, Animation::class) ?: return

    pose(animation)
    world.add(entityId, Emoting)
  }
}
