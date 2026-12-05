package net.bestia.zone.cartography.chart

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Merge Charts: joins the two held charts `args[0]` and `args[1]` into a new one, using both up. Every master
 * knows it, see [EveryMasterSkills]; the client casts it from the window that using a chart opens.
 */
@Component
class MergeCharts(
  private val casts: ChartCasts,
  private val charts: ChartService,
) : SkillStrategy {

  override fun checkCastStart(world: World, casterId: EntityId, skillLevel: Int, args: List<Long>): OpError? {
    val first = args.getOrNull(0)
    val second = args.getOrNull(1)
    if (first != null && first == second) return OpError.CHART_MERGE_SAME

    val isHeld = casts.isHeld(world, casterId, first) && casts.isHeld(world, casterId, second)
    return if (isHeld) null else OpError.CHART_NOT_FOUND
  }

  override fun isCastPossible(ctx: SkillContext): Boolean = true

  override fun execute(ctx: SkillContext): Damage? {
    val first = ctx.args.getOrNull(0) ?: return null
    val second = ctx.args.getOrNull(1) ?: return null
    val masterId = ctx.world.masterIdOf(ctx.casterId) ?: return null
    val accountId = ctx.world.accountIdOf(ctx.casterId) ?: return null

    // Held is checked again in the transaction: either chart may have been dropped or traded during the bar.
    casts.writeOffTick(ctx.casterId, accountId, masterId, consumed = listOf(first, second)) {
      charts.merge(masterId, first, second)
    }

    return null
  }
}
