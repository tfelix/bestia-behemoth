package net.bestia.zone.townsfolk.smith

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.OptionKind
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import net.bestia.zone.townsfolk.smith.SmithRepairService.Outcome
import net.bestia.zone.townsfolk.smith.SmithRepairService.Quote
import org.springframework.stereotype.Component

/**
 * A town smith mends the asker's worn gear for coins. The mend option carries the price it was quoted at, so the
 * conversation stays stateless and a player never pays a price they were not shown.
 */
@Component
class SmithRepairTopicProvider(
  private val repairs: SmithRepairService,
  private val world: WorldView,
) : DialogTopicProvider {

  override val pinned = true

  /** After the shop. */
  override val order = 6

  override fun owns(topicId: Int): Boolean = Topics.owns(Topics.REPAIR, topicId)

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    if (speaker.business != SMITHING) return emptyList()

    return listOf(ConversationOption(Topics.REPAIR + ASK, TextRef(ASK_KEY)))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    if (speaker.business != SMITHING) return null

    val local = Topics.localOf(Topics.REPAIR, topicId)

    return world.modify(asker.entityId) { holderId ->
      when {
        local == ASK -> repairs.quote(this, holderId, speaker.settlement)?.let(::offer)
        local >= MEND -> repairs.repair(this, holderId, speaker.settlement, (local - MEND).toLong())?.let(::answer)
        else -> null
      }
    }
  }

  private fun offer(quote: Quote): ConversationNode {
    if (quote.pieces == 0) return ConversationNode(TextRef(NOTHING_KEY), emptyList())

    val price = TextArg.Number(quote.total)
    val mend = Topics.REPAIR + MEND + quote.total.toInt()

    return ConversationNode(
      TextRef(OFFER_KEY, mapOf(SLOT_PIECES to TextArg.Number(quote.pieces.toLong()), SLOT_PRICE to price)),
      listOf(ConversationOption(mend, TextRef(MEND_KEY, mapOf(SLOT_PRICE to price)), OptionKind.ACTION)),
    )
  }

  private fun answer(outcome: Outcome): ConversationNode {
    return when (outcome) {
      is Outcome.Done -> ConversationNode(TextRef(DONE_KEY, mapOf(SLOT_PIECES to TextArg.Number(outcome.pieces.toLong()))), emptyList())
      is Outcome.CannotAfford -> ConversationNode(TextRef(CANNOT_AFFORD_KEY, mapOf(SLOT_PRICE to TextArg.Number(outcome.total))), emptyList())
      is Outcome.PriceChanged -> offer(outcome.quote)
      Outcome.NothingToMend -> ConversationNode(TextRef(NOTHING_KEY), emptyList())
    }
  }

  private companion object {
    /** The smithing trade's `BusinessType.id`, see `economy.yml`. */
    const val SMITHING = "blacksmith"

    const val ASK = 1

    /** Followed by the total the player was quoted. */
    const val MEND = 1_000

    const val ASK_KEY = "TALK_REPAIR_ASK"
    const val OFFER_KEY = "TALK_REPAIR_OFFER"
    const val MEND_KEY = "TALK_REPAIR_MEND"
    const val DONE_KEY = "TALK_REPAIR_DONE"
    const val CANNOT_AFFORD_KEY = "TALK_REPAIR_CANNOT_AFFORD"
    const val NOTHING_KEY = "TALK_REPAIR_NOTHING"

    const val SLOT_PIECES = "pieces"
    const val SLOT_PRICE = "price"
  }
}
