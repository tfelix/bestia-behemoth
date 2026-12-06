package net.bestia.zone.faction.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.casting.WardRites
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Raise a Ward (`skills.yml` FACTION_RAISE_A_WARD), Eternity's rank 1 skill: a ward pillar where the caster stands. */
@Component
class FactionRaiseAWard(private val wards: WardRites) : SkillStrategy {

  /** Asked early so the player does not wait out the cast bar for nothing; the ward asks again when it resolves. */
  override fun checkCastStart(world: World, casterId: EntityId, skillLevel: Int, args: List<Long>): OpError? {
    return wards.refusal(world, casterId)
  }

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return true
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.raiseWard()
    return null
  }
}
