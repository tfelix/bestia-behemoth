package net.bestia.zone.pantheon

import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import org.springframework.stereotype.Component

/**
 * Any townsperson but the priest can say which beast the town spares. Sampled rather than pinned, so it turns up
 * now and then instead of crowding every conversation.
 */
@Component
class SacredBeastTopicProvider(
  private val patrons: TownPatrons,
  private val texts: PatronTexts,
) : DialogTopicProvider {

  override val pinned = false

  override val order = 0

  override fun owns(topicId: Int): Boolean {
    return Topics.owns(Topics.SACRED_BEAST, topicId)
  }

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    if (speaker.occupation.id == PatronTexts.PRIEST || patrons.of(speaker.settlement)?.sacredSpecies == null) {
      return emptyList()
    }

    return listOf(ConversationOption(Topics.SACRED_BEAST + ASK, TextRef(ASK_KEY)))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    val patron = patrons.of(speaker.settlement)?.takeIf { it.sacredSpecies != null } ?: return null

    return ConversationNode(TextRef(ANSWER_KEY, texts.slotsOf(patron)), emptyList())
  }

  private companion object {
    const val ASK = 1

    const val ASK_KEY = "TALK_SACRED_ASK"
    const val ANSWER_KEY = "TALK_SACRED_ANSWER"
  }
}
