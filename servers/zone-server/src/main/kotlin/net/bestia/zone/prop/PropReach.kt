package net.bestia.zone.prop

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import kotlin.math.abs

/** Whether a prop is close enough to be used, for every [PropInteraction] that has no rule of its own. */
@Component
class PropReach(
  private val worldService: WorldService,
) {

  fun within(world: World, actorId: EntityId, propId: EntityId): Boolean {
    val actorAt = world.get(actorId, Position::class)?.toVec3L() ?: return false
    val pose = world.get(propId, PropPose::class)
    val visual = world.get(propId, StaticVisual::class)

    if (pose == null || visual == null) {
      val propAt = world.get(propId, Position::class)?.toVec3L() ?: return false
      return actorAt.distance(propAt) <= REACH_TILES
    }

    // The footprint is flat, so without the height a chest in a tomb would open from the meadow above it.
    return abs(actorAt.z - pose.position.z) <= REACH_TILES &&
      PropFootprint.distanceTo(actorAt, pose, visual, worldService.config.voxelSize) <= REACH_TILES
  }

  companion object {
    /** The client stops two tiles out, and one more absorbs latency. */
    const val REACH_TILES = 3.0
  }
}
