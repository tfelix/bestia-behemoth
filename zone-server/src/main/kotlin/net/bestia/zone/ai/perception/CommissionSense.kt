package net.bestia.zone.ai.perception

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.CommissionHandover
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.identity.ecs.OwnedBestia
import org.springframework.stereotype.Component

/** Notices that an owned bestia stands in the town a commission it carries is for, and where that town's board is. */
@Component
class CommissionSense(
  private val handovers: CommissionHandover = CommissionHandover.NONE,
) : Sense {

  override val name = "commission"

  override val intervalSeconds = 2f

  override val reads: ComponentClassSet = setOf(OwnedBestia::class) + handovers.reads

  override fun sense(context: SenseContext) {
    if (!context.world.has(context.entityId, OwnedBestia::class)) return

    val board = handovers.boardFor(context.world, context.entityId)
    if (board == null) {
      context.forget(BestiaDomain.HANDOVER_BOARD)
      return
    }
    context.remember(BestiaDomain.HANDOVER_BOARD, board)
    context.forget(BestiaDomain.HANDED_OVER)
  }
}
