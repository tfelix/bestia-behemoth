package net.bestia.zone.ai.bt.leaves

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId

/**
 * Closes on [targetId] wherever it goes, and succeeds while it is within [reach].
 *
 * Unlike [MoveTo] it reads the target's position live, and turns the walk under way after it.
 */
class Pursue(
  private val targetId: EntityId,
  private val reach: Long,
  private val locomotion: Locomotion,
) : BtNode {

  private var nextTurnTick = 0L

  override fun tick(context: BtContext): Status {
    val world = context.world
    if (!world.isAlive(targetId)) return Status.FAILURE
    val target = world.get(targetId, Position::class)?.toVec3L() ?: return Status.FAILURE

    if (locomotion.distanceTo(world, context.entityId, target) <= reach) {
      locomotion.stopAfterStep(world, context.entityId)
      return Status.SUCCESS
    }

    if (context.currentTick < nextTurnTick && locomotion.isMoving(world, context.entityId)) return Status.RUNNING

    nextTurnTick = context.currentTick + TICKS_BETWEEN_TURNS
    return if (locomotion.redirect(context, target, reach, isChase = true)) Status.RUNNING else Status.FAILURE
  }

  override fun toString(): String = "Pursue(target=$targetId, reach=$reach)"

  private companion object {
    /** A quarter of a second: each turn costs a search and a message to every observer. */
    const val TICKS_BETWEEN_TURNS = 5L
  }
}
