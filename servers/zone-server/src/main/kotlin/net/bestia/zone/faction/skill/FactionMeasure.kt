package net.bestia.zone.faction.skill

import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import org.springframework.stereotype.Component

/** Measure (`FACTION_MEASURE` in `skills.yml`), the Circle's rank 2 skill. See [net.bestia.zone.faction.sense.FactionSenses]. */
@Component
class FactionMeasure : SkillStrategy {

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return true
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.measureMana()

    return null
  }
}
