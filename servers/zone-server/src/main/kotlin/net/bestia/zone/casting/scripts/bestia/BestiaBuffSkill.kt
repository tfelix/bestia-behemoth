package net.bestia.zone.casting.scripts.bestia

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The buff archetype: the status its row names, EMPOWERED when it names none, on the caster or the friend it was
 * cast at. Centred on the caster with a reach, like War Cry, it reaches every friend around.
 */
@Component
class BestiaBuffSkill : SkillStrategy {

  override fun isCastPossible(ctx: SkillContext): Boolean {
    // A rage is paid for with fatigue, and no fresh rage until that is over.
    return !(statusOf(ctx) == StatusEffectId.ENRAGED && ctx.world.hasEffect(ctx.casterId, StatusEffectId.FATIGUE.id))
  }

  override fun execute(ctx: SkillContext): Damage? {
    val status = statusOf(ctx)
    val amount = if (status in ENDOWMENTS) Element.valueOf(ctx.skill.element).ordinal else 0

    recipientsOf(ctx).forEach { ctx.world.applyStatusEffect(it, status.id, ctx.skillLevel, amount) }

    return null
  }

  override fun landsOn(ctx: SkillContext): EntityId {
    if (reachesAllAround(ctx)) return ctx.casterId

    // The AI casts every skill at its enemy, so a buff aimed at a foe lands on the caster instead.
    return ctx.targetEntityId?.takeUnless { ctx.world.isFoe(it) } ?: ctx.casterId
  }

  private fun recipientsOf(ctx: SkillContext): List<EntityId> {
    if (!reachesAllAround(ctx)) return listOf(landsOn(ctx))

    val centre = ctx.world.positionOf(ctx.casterId) ?: return listOf(ctx.casterId)
    val edge = ctx.skill.mechanics.reach * 2L

    return ctx.world.entitiesInCube(centre, edge).filter { it == ctx.casterId || !ctx.world.isFoe(it) }
  }

  private fun reachesAllAround(ctx: SkillContext): Boolean {
    return ctx.skill.mechanics.selfCentred && ctx.skill.mechanics.reach > 0
  }

  private fun statusOf(ctx: SkillContext): StatusEffectId {
    return ctx.skill.statusEffect?.let { StatusEffectId.valueOf(it) } ?: StatusEffectId.EMPOWERED
  }

  private companion object {
    val ENDOWMENTS = setOf(StatusEffectId.ENDOWED, StatusEffectId.ARMOR_ENDOWED)
  }
}
