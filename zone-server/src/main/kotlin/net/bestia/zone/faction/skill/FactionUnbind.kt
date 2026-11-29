package net.bestia.zone.faction.skill

import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import org.springframework.stereotype.Component

/** Unbind (`skills.yml` FACTION_UNBIND), Chaos's rank 4 skill: breaks the seal stone it is aimed at. */
@Component
class FactionUnbind : SkillStrategy {

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return ctx.targetPosition != null
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.targetPosition?.let { ctx.world.unbindSealStone(it) }
    return null
  }
}
