package net.bestia.zone.ai.domain.bestia.action

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.bt.leaves.MoveTo
import net.bestia.zone.ai.bt.sequence
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.CommissionHandover
import net.bestia.zone.ai.domain.bestia.HandoverBoard
import net.bestia.zone.prop.PlayerStructureService

/** Grounds [BestiaDomain.Goals.HAND_OVER_COMMISSION]: walks to the board of the town its work is for and clicks it. */
class HandOverCommissionActionTemplate(
  private val locomotion: Locomotion,
  private val handovers: CommissionHandover,
) : ActionTemplate {
  override val id = "handOverCommission"

  override fun ground(state: WorldState): List<Action> {
    val position = state.get(BestiaDomain.POSITION) ?: return emptyList()
    val board = state.get(BestiaDomain.HANDOVER_BOARD) ?: return emptyList()

    return listOf(
      Action(
        name = "handOverCommission(${board.boardEntityId})",
        effects = listOf(Effects.set(BestiaDomain.HANDED_OVER, true)),
        cost = { board.position.distance(position).toFloat() + 1f },
        behavior = {
          sequence {
            +MoveTo(board.position, locomotion, arrivalRadius = REACH)
            +HandOver(board, handovers)
          }
        },
      )
    )
  }

  private class HandOver(private val board: HandoverBoard, private val handovers: CommissionHandover) : BtNode {
    override fun tick(context: BtContext): Status {
      handovers.handOver(context.world, context.entityId, board)
      return Status.SUCCESS
    }

    override fun toString(): String = "HandOver(${board.boardEntityId})"
  }

  private companion object {
    /** Inside the board's own reach check. */
    const val REACH = PlayerStructureService.RANGE_TILES - 1
  }
}
