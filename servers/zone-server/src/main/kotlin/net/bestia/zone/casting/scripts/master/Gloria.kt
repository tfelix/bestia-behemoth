package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Gloria (`M_GLORIA` in `skills.yml`): [StatusEffectId.GLORIA] on the caster's party in sight and their bestias. */
@Component
class Gloria : SkillStrategy {

  override fun isCastPossible(ctx: SkillContext): Boolean = true

  override fun landsOn(ctx: SkillContext): EntityId {
    return ctx.casterId
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.partyNear().forEach { ctx.world.applyStatusEffect(it, StatusEffectId.GLORIA.id, level = 1) }

    return null
  }
}
