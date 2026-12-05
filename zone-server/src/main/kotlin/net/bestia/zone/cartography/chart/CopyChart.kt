package net.bestia.zone.cartography.chart

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Copy Chart: copies the held chart `args[0]` onto empty paper. The cast takes the paper and ink as its reagents.
 * Learned by itself with Cartography 2, see [net.bestia.zone.master.skill.AutoLearnedSkills].
 */
@Component
class CopyChart(
  private val casts: ChartCasts,
  private val charts: ChartService,
) : SkillStrategy {

  override fun checkCastStart(world: World, casterId: EntityId, skillLevel: Int, args: List<Long>): OpError? {
    return if (casts.isHeld(world, casterId, args.firstOrNull())) null else OpError.CHART_NOT_FOUND
  }

  override fun isCastPossible(ctx: SkillContext): Boolean = true

  override fun execute(ctx: SkillContext): Damage? {
    val chart = ctx.args.firstOrNull() ?: return null
    val masterId = ctx.world.masterIdOf(ctx.casterId) ?: return null
    val accountId = ctx.world.accountIdOf(ctx.casterId) ?: return null

    casts.writeOffTick(ctx.casterId, accountId, masterId, consumed = emptyList()) { charts.copy(masterId, chart) }

    return null
  }
}
