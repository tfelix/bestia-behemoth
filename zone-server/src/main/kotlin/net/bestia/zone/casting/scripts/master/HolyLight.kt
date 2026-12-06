package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.damage.ElementalSpell
import net.bestia.zone.battle.EntityBattleContext
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.BasicMagicSkillStrategy
import net.bestia.zone.casting.SkillContext
import org.springframework.stereotype.Component

/** Holy Light (`M_HOLY_LIGHT` in `skills.yml`): a holy bolt of `MATK * (100% + 10%/lv)`, weighed by element, less MDEF. */
@Component
class HolyLight(losService: LineOfSightService) : BasicMagicSkillStrategy(losService) {

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return ctx.battle is EntityBattleContext && super.isCastPossible(ctx)
  }

  override fun execute(ctx: SkillContext): Damage? {
    val battle = ctx.battle as? EntityBattleContext ?: return null

    return damageOf(battle, ctx.skillLevel, ignoresMagicDefense = false)
  }

  companion object {

    /** Shared with Master Turn Undead, whose blow is a Holy Light of the same level that pierces MDEF. */
    fun damageOf(battle: EntityBattleContext, level: Int, ignoresMagicDefense: Boolean): Damage {
      val matk = battle.attacker.derivedStatusValues.matk + battle.weapon.matk
      val raw = matk * (100 + MATK_PERCENT_PER_LEVEL * level.coerceIn(1, MAX_LEVEL)) / 100f
      return ElementalSpell.land(raw, battle, ignoreDefense = ignoresMagicDefense, element = Element.HOLY)
    }

    private const val MAX_LEVEL = 5
    private const val MATK_PERCENT_PER_LEVEL = 10
    private const val MIN_DAMAGE = 1
  }
}
