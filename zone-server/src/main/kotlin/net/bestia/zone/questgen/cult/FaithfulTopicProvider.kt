package net.bestia.zone.questgen.cult

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.OptionKind
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/**
 * A family that keeps a persecuted cult in secret opens up to a master who shows them its sign. Nobody else is
 * offered the topic, and nobody is once the cult is wiped out.
 */
@Component
class FaithfulTopicProvider(
  private val faithful: HiddenFaithful,
  private val fates: CultFates,
  private val masters: MasterEntityResolver,
  private val world: WorldView,
  private val worldService: WorldService,
  private val shop: CultShop,
) : DialogTopicProvider {

  override val pinned = true

  override fun owns(topicId: Int): Boolean {
    return Topics.owns(Topics.HIDDEN_FAITH, topicId)
  }

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    return emptyList()
  }

  override fun rootOptions(speaker: Speaker, asker: Asker?): List<ConversationOption> {
    val cult = asker?.let { hiddenCultOf(it, speaker) } ?: return emptyList()

    return listOf(ConversationOption(Topics.HIDDEN_FAITH + SIGN, TextRef(SIGN_KEY, slotsOf(cult))))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    val cult = hiddenCultOf(asker, speaker) ?: return null
    if (Topics.localOf(Topics.HIDDEN_FAITH, topicId) == TRADE) {
      val refusal = world.modify(asker.entityId) { id ->
        masters.masterEntityOf(this, id)?.let { shop.openFor(this, it, speaker.entityId, cult) } ?: OpError.SHOP_NONE_HERE
      }
      return ConversationNode(TextRef(if (refusal == null) OPENED_KEY else CLOSED_KEY), emptyList())
    }

    // Once a master sheltered them, they sell to whoever knows the sign.
    val trade = ConversationOption(Topics.HIDDEN_FAITH + TRADE, TextRef(TRADE_KEY), OptionKind.ACTION).takeIf { shop.isOpen(cult) }

    return ConversationNode(TextRef(SECRET_KEY, slotsOf(cult)), listOfNotNull(trade))
  }

  /** The cult [speaker]'s family keeps, when [asker]'s master knows its sign and it was not wiped out. */
  fun hiddenCultOf(asker: Asker, speaker: Speaker): Int? {
    val cult = faithful.cultOf(speaker.settlement, speaker.household)?.takeIf { fates.of(it) != CultFates.Fate.WIPED_OUT } ?: return null
    val knowsSign = world.read {
      masters.masterEntityOf(this, asker.entityId)?.let { get(it, KnownFacts::class) }?.knows(CultSigns.signOf(cult)) == true
    }

    return cult.takeIf { knowsSign }
  }

  private fun slotsOf(cult: Int): Map<String, TextArg> {
    return mapOf(SLOT_CULT to TextArg.Name(ChronicleNames.cultOf(worldService.generated.world.chronicle, cult).orEmpty()))
  }

  private companion object {
    const val SIGN = 1
    const val TRADE = 2

    const val SIGN_KEY = "TALK_CULT_SIGN"
    const val SECRET_KEY = "TALK_CULT_SECRET"
    const val TRADE_KEY = "TALK_CULT_TRADE"
    const val OPENED_KEY = "TALK_CULT_TRADE_OPENED"
    const val CLOSED_KEY = "TALK_CULT_TRADE_CLOSED"
    const val SLOT_CULT = "cult"
  }
}
