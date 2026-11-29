package net.bestia.zone.faction.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.BasicMagicSkillStrategy
import net.bestia.zone.casting.RitualBoost
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldevent.rift.RiftGate
import org.springframework.stereotype.Component

/** Kindle (`skills.yml` FACTION_KINDLE), the Order of Chaos's rite: feeds a rift at its gate. */
@Component
class FactionKindle(losService: LineOfSightService) : BasicMagicSkillStrategy(losService) {

  /** Asked early so the player does not wait out the cast bar for nothing; resolution asks again. */
  override fun checkCastStart(world: World, casterId: EntityId, skillLevel: Int, args: List<Long>): OpError? {
    return if (RitualBoost.heldBy(world, casterId) == null) OpError.FACTION_RITE_NEEDS_CHARGE else null
  }

  override fun checkTarget(
    world: World,
    casterId: EntityId,
    targetEntityId: EntityId?,
    skillLevel: Int,
    args: List<Long>,
  ): OpError? {
    val isGate = targetEntityId != null && world.has(targetEntityId, RiftGate::class)
    return if (isGate) null else OpError.FACTION_NOT_A_RIFT_GATE
  }

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return ctx.ritual != null && ctx.targetEntityId != null && super.isCastPossible(ctx)
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.targetEntityId?.let { ctx.world.kindleRift(it) }
    return null
  }
}
