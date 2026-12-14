package net.bestia.zone.cards.match

import net.bestia.bnet.proto.CardActionProto.CardAction
import net.bestia.bnet.proto.CardMatchViewSmsgProto.CardMatchViewSMSG
import net.bestia.bnet.proto.CardMatchViewSmsgProto.CardMatchViewSMSG.Awaiting.Kind

/**
 * Picks a move from a view the way a hasty player would: keep the hand, play a Wellspring, pay for the first card it
 * can, attack with all and never guard. Enough to play a match to its end. Send [CardAction.Pass] if a move is
 * refused.
 */
object CardAutopilot {

  fun next(view: CardMatchViewSMSG): CardAction {
    val options = view.options
    val action = CardAction.newBuilder()
    when (view.awaiting.kind) {
      Kind.KIND_MULLIGAN -> action.setKeep(CardAction.Keep.getDefaultInstance())
      Kind.KIND_ARRANGE -> action.setArrange(CardAction.Arrange.newBuilder().addAllTop(view.arrangeList.indices))
      Kind.KIND_DISCARD -> action.setDiscard(CardAction.Discard.newBuilder().setPosition(view.handList.first().position))
      Kind.KIND_UPKEEP -> if (options.upkeep.canPay) {
        action.setPayUpkeep(CardAction.PayUpkeep.getDefaultInstance())
      } else {
        action.setSkipUpkeep(CardAction.SkipUpkeep.getDefaultInstance())
      }

      Kind.KIND_ATTACKERS -> action.setAttack(CardAction.Attack.newBuilder().addAllAttackers(options.attackersList))
      Kind.KIND_GUARDS -> action.setGuard(CardAction.Guard.getDefaultInstance())
      else -> return initiative(view)
    }
    return action.build()
  }

  private fun initiative(view: CardMatchViewSMSG): CardAction {
    val options = view.options
    val action = CardAction.newBuilder()
    when {
      options.wellspringsCount > 0 ->
        action.setPlayWellspring(CardAction.PlayWellspring.newBuilder().setPosition(options.getWellsprings(0)))

      options.invokesCount > 0 && options.channelsCount > 0 ->
        action.setChannel(CardAction.Channel.newBuilder().setSource(options.getChannels(0)))

      options.invokesCount > 0 -> {
        val invoke = options.getInvokes(0)
        val pay = CardAction.Invoke.newBuilder().setPosition(invoke.position)
        invoke.targetsList.firstOrNull()?.let { pay.setTarget(it) }
        action.setInvoke(pay)
      }

      else -> action.setPass(CardAction.Pass.getDefaultInstance())
    }
    return action.build()
  }

  val PASS: CardAction = CardAction.newBuilder().setPass(CardAction.Pass.getDefaultInstance()).build()
}
