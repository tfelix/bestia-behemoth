package net.bestia.zone.casting.scripts.bestia

import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.battle.ecs.effects.AreaEffect
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.BasicMagicSkillStrategy
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import kotlin.math.roundToLong

/**
 * A ward or a mire laid on the ground: no damage, only the status its area keeps refreshing on whoever stands
 * inside, like Quagmire's on foes or Wind Ward's on friends. See [BestiaSkillMechanics.areaMechanics].
 */
@Component
class BestiaZoneSkill(
  losService: LineOfSightService,
) : BasicMagicSkillStrategy(losService) {

  override fun isUseful(world: World, skill: Skill, casterId: EntityId, targetId: EntityId): Boolean {
    val status = skill.mechanics.zoneStatus?.let { StatusEffectId.valueOf(it) } ?: return true
    val meantFor = if (skill.archetype?.helpsOwnSide == true) casterId else targetId

    return !BestiaSkillMechanics.isUp(world, meantFor, status)
  }

  override fun execute(ctx: SkillContext): Damage? {
    val centre = BestiaSkillMechanics.centreOf(ctx)
    val seconds = ctx.skill.mechanics.areaSeconds.takeIf { it > 0f } ?: DEFAULT_SECONDS
    val mechanics = BestiaSkillMechanics.areaMechanics(ctx, centre)

    ctx.world.spawnAreaEffect(
      centre = centre,
      visualId = BestiaAreaVisual.zoneOf(mechanics.zoneStatus, ctx.battle.usedAttack.attackElement),
      effect = AreaEffect.lasting(
        casterId = ctx.casterId,
        skillId = ctx.skillId,
        skillLevel = ctx.skillLevel,
        radiusTiles = ctx.battle.usedAttack.aoeRadius?.roundToLong() ?: DEFAULT_RADIUS_TILES,
        damagePerTick = 0,
        tickIntervalSeconds = TICK_SECONDS,
        durationSeconds = seconds,
        element = ctx.battle.usedAttack.attackElement,
        mechanics = mechanics
      )
    )

    return null
  }

  private companion object {
    const val DEFAULT_SECONDS = 10f
    const val DEFAULT_RADIUS_TILES = 2L
    /** Shorter than the zone statuses last, so walking out ends them within a second or two. */
    const val TICK_SECONDS = 0.5f
  }
}
