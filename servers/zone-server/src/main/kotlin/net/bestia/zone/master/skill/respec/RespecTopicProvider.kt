package net.bestia.zone.master.skill.respec

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.master.skill.respec.SkillRespecService.Outcome
import net.bestia.zone.master.skill.respec.SkillRespecService.Quote
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.OptionKind
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import org.springframework.stereotype.Component

/**
 * A town priest performs the rite of forgetting: a respec for coins. The priest because every settlement has a
 * temple, and a master's skills come from its bond to mana, which is the temple's business.
 *
 * The perform option carries the respec count its price was quoted for, so the conversation stays stateless and a
 * player never pays a price they were not shown.
 */
@Component
class RespecTopicProvider(
  private val respecs: SkillRespecService,
  private val world: WorldView,
  private val masters: MasterEntityResolver,
) : DialogTopicProvider {

  override val pinned = true

  override val order = 6

  override fun owns(topicId: Int): Boolean = Topics.owns(Topics.RESPEC, topicId)

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    if (speaker.occupation.id != PRIEST) return emptyList()

    return listOf(ConversationOption(Topics.RESPEC + ASK, TextRef(ASK_KEY)))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    if (speaker.occupation.id != PRIEST) return null

    val local = Topics.localOf(Topics.RESPEC, topicId)

    return world.modify(asker.entityId) {
      val masterEntityId = masters.masterEntityOf(this, asker.entityId) ?: return@modify null
      when {
        local == ASK -> respecs.quote(this, masterEntityId)?.let(::offer)
        local >= PERFORM -> respecs.respec(this, asker.accountId, masterEntityId, local - PERFORM)?.let(::answer)
        else -> null
      }
    }
  }

  private fun offer(quote: Quote): ConversationNode {
    if (quote.points == 0) return ConversationNode(TextRef(NOTHING_KEY), emptyList())

    val price = TextArg.Number(quote.price)
    val perform = Topics.RESPEC + PERFORM + quote.respecs

    return ConversationNode(
      TextRef(OFFER_KEY, mapOf(SLOT_POINTS to TextArg.Number(quote.points.toLong()), SLOT_PRICE to price)),
      listOf(ConversationOption(perform, TextRef(PERFORM_KEY, mapOf(SLOT_PRICE to price)), OptionKind.ACTION)),
    )
  }

  private fun answer(outcome: Outcome): ConversationNode {
    return when (outcome) {
      is Outcome.Done -> ConversationNode(TextRef(DONE_KEY, mapOf(SLOT_POINTS to TextArg.Number(outcome.points.toLong()))), emptyList())
      is Outcome.CannotAfford -> ConversationNode(TextRef(CANNOT_AFFORD_KEY, mapOf(SLOT_PRICE to TextArg.Number(outcome.price))), emptyList())
      is Outcome.PriceChanged -> offer(outcome.quote)
      Outcome.NothingToForget -> ConversationNode(TextRef(NOTHING_KEY), emptyList())
    }
  }

  private companion object {
    /** The town temple's occupation in `occupations.yml`. */
    const val PRIEST = "priest"

    const val ASK = 1

    /** Followed by the respec count the price was quoted for. */
    const val PERFORM = 1_000

    const val ASK_KEY = "RESPEC_ASK"
    const val OFFER_KEY = "RESPEC_OFFER"
    const val PERFORM_KEY = "RESPEC_PERFORM"
    const val DONE_KEY = "RESPEC_DONE"
    const val CANNOT_AFFORD_KEY = "RESPEC_CANNOT_AFFORD"
    const val NOTHING_KEY = "RESPEC_NOTHING"

    const val SLOT_POINTS = "points"
    const val SLOT_PRICE = "price"
  }
}
