package net.bestia.zone.casting.scripts.master

import net.bestia.zone.battle.ecs.effects.AreaEffect
import net.bestia.zone.battle.ecs.effects.AreaMechanics
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillLevelCost
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.skill.SkillArea
import net.bestia.zone.skill.persistence.Skill
import org.springframework.stereotype.Component

/**
 * Land Protector (`M_LAND_PROTECTOR` in `skills.yml`): a zone of 3 m, 1 m more per level, for 15 s, 10 s more per level, in which no
 * ground spell takes root unless its Potency wins. See `GroundWards`.
 */
@Component
class LandProtector : SkillStrategy {

  override fun costOf(skill: Skill, level: Int): SkillLevelCost {
    return SkillLevelCost.of(skill).copy(area = SkillArea(tiles = radiusOf(level).toInt()))
  }

  override fun isCastPossible(ctx: SkillContext): Boolean = ctx.targetPosition != null

  override fun execute(ctx: SkillContext): Damage? {
    val at = ctx.targetPosition ?: return null
    val level = ctx.skillLevel.coerceIn(1, MAX_LEVEL)

    ctx.world.spawnAreaEffect(
      centre = at,
      visualId = FIRST_VISUAL_ID + level - 1,
      effect = AreaEffect.lasting(
        casterId = ctx.casterId,
        skillId = ctx.skillId,
        skillLevel = level,
        radiusTiles = radiusOf(level),
        damagePerTick = 0,
        tickIntervalSeconds = TICK_SECONDS,
        durationSeconds = BASE_SECONDS + SECONDS_PER_LEVEL * (level - 1),
        mechanics = AreaMechanics(blocksGroundSpells = true),
      ).copy(potency = ctx.potency),
    )

    return null
  }

  private companion object {
    const val MAX_LEVEL = 3
    const val BASE_RADIUS = 3L
    const val BASE_SECONDS = 15f
    const val SECONDS_PER_LEVEL = 10f
    const val TICK_SECONDS = 1f

    /** Lv.1's in the client's `EffectVisual/DB`, sized to its radius; Lv.2 and Lv.3 follow it. */
    const val FIRST_VISUAL_ID = 33L

    fun radiusOf(level: Int): Long {
      return BASE_RADIUS + level.coerceIn(1, MAX_LEVEL) - 1
    }
  }
}
