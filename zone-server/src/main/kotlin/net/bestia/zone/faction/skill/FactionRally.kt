package net.bestia.zone.faction.skill

import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import org.springframework.stereotype.Component

/** Rally (`skills.yml` id 1504), every Order's rank 3 skill. See [net.bestia.zone.faction.sense.FactionRallies]. */
@Component
class FactionRally : SkillStrategy {

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return true
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.callRally()

    return null
  }
}
