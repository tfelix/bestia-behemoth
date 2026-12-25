package net.bestia.zone.casting.scripts.bestia

import java.util.Random
import net.bestia.zone.battle.damage.ElementalSpell
import net.bestia.zone.battle.EntityBattleContext
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.attack.ThreadLocalRandomSource
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.battle.damage.Heal
import net.bestia.zone.battle.damage.HitDamage
import net.bestia.zone.battle.damage.Miss
import net.bestia.zone.battle.damage.splitInto
import net.bestia.zone.casting.BasicMagicSkillStrategy
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The bolt archetype: the Firebolt formula `((lv/4 + INT) * skillLv + MATK) * coef - SoftMDEF`
 * from `bestia_blueprint.yaml`, weighed by the skill's element against the target's and split into one hit per skill
 * level. A chaining bolt then jumps on to further foes, each jump a single hit and a little weaker.
 */
@Component
open class BestiaMagicSkill(
  losService: LineOfSightService,
  private val random: Random = ThreadLocalRandomSource,
) : BasicMagicSkillStrategy(losService) {

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return ctx.battle is EntityBattleContext && super.isCastPossible(ctx)
  }

  override fun execute(ctx: SkillContext): Damage? {
    val battle = ctx.battle as? EntityBattleContext ?: return null
    val target = ctx.targetEntityId ?: return null
    val mechanics = ctx.skill.mechanics

    val landed = ElementalSpell.land(rawDamageOf(ctx), battle, ignoreDefense = mechanics.ignoreDefense)
    // A bolt the target's element drinks heals it once, carrying nothing a hit would.
    if (landed is Heal) {
      return landed
    }

    val rolled = BestiaSkillMechanics.strike(mechanics, random) { landed }
    val damage = rolled.splitInto(rolled.hits * ctx.skillLevel)
    BestiaSkillMechanics.afterHit(ctx, target, damage, random)
    chain(ctx, target, damage)

    return damage
  }

  override fun strengthOf(ctx: SkillContext): Float {
    return rawDamageOf(ctx) * BestiaSkillMechanics.averageHits(ctx.skill.mechanics)
  }

  private fun rawDamageOf(ctx: SkillContext): Float {
    return BestiaSpellPower.of(ctx) * ctx.attackCoefficient
  }

  /**
   * Jumps to the nearest foe within [net.bestia.zone.skill.persistence.SkillMechanics.chainHop] of the last one hit,
   * up to its target count. Each jump keeps [CHAIN_FALLOFF] of the damage before it, weighed no further: a chain
   * is decided at the first target.
   */
  private fun chain(ctx: SkillContext, first: EntityId, damage: Damage) {
    val mechanics = ctx.skill.mechanics
    if (mechanics.chainTargets <= 0 || damage is Miss) return

    val hit = mutableSetOf(first)
    var from = first
    var amount = damage.amount.toFloat()

    repeat(mechanics.chainTargets) {
      val at = ctx.world.positionOf(from) ?: return
      val next = ctx.world.livingInCube(at, mechanics.chainHop * 2L)
        .firstOrNull { it !in hit && ctx.world.isFoe(it) && isInSight(ctx, at, it) }
        ?: return

      amount *= CHAIN_FALLOFF
      val jump = HitDamage(amount.toInt().coerceAtLeast(MIN_DAMAGE))
      ctx.world.apply(next, jump)
      BestiaSkillMechanics.afterHit(ctx, next, jump, random)
      hit.add(next)
      from = next
    }
  }

  /** A bolt jumps through the air, not through a wall. */
  private fun isInSight(ctx: SkillContext, from: Vec3L, candidate: EntityId): Boolean {
    val at = ctx.world.positionOf(candidate) ?: return false

    return losService.hasLineOfSight(from, at)
  }

  private companion object {
    const val MIN_DAMAGE = 1
    const val CHAIN_FALLOFF = 0.8f
  }
}
