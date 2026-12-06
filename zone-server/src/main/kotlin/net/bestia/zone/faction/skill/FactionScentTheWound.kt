package net.bestia.zone.faction.skill

import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import org.springframework.stereotype.Component

/** Scent the Wound (`FACTION_SCENT_THE_WOUND` in `skills.yml`), Chaos's rank 3 skill. See [net.bestia.zone.faction.sense.FactionSenses]. */
@Component
class FactionScentTheWound : SkillStrategy {

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return true
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.scentWounds()

    return null
  }
}
