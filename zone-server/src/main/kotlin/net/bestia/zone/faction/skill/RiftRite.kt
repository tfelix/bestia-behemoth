package net.bestia.zone.faction.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.casting.BasicMagicSkillStrategy
import net.bestia.zone.casting.RitualBoost
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldevent.rift.RiftGate

/** An Order's rite at a rift: cast at its gate, and most only with the charge of a ritual. */
abstract class RiftRite(losService: LineOfSightService) : BasicMagicSkillStrategy(losService) {

  protected open val needsCharge: Boolean = true

  /** Asked early so the player does not wait out the cast bar for nothing; resolution asks again. */
  override fun checkCastStart(world: World, casterId: EntityId, skillLevel: Int, args: List<Long>): OpError? {
    return if (needsCharge && RitualBoost.heldBy(world, casterId) == null) OpError.FACTION_RITE_NEEDS_CHARGE else null
  }

  override fun checkTarget(
    world: World,
    casterId: EntityId,
    targetEntityId: EntityId?,
    skillLevel: Int,
    args: List<Long>,
  ): OpError? {
    if (targetEntityId == null || !world.has(targetEntityId, RiftGate::class)) {
      return OpError.FACTION_NOT_A_RIFT_GATE
    }

    return checkGate(world, targetEntityId)
  }

  /** What else refuses this rite at a [gate]. */
  protected open fun checkGate(world: World, gate: EntityId): OpError? {
    return null
  }

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return (!needsCharge || ctx.ritual != null) && ctx.targetEntityId != null && super.isCastPossible(ctx)
  }
}
