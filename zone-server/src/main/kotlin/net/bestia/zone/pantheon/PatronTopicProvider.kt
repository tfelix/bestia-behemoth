package net.bestia.zone.pantheon

import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import org.springframework.stereotype.Component

/** A town priest names the temple's god, what it keeps, and the beast the town spares for it. */
@Component
class PatronTopicProvider(
  private val patrons: TownPatrons,
  private val texts: PatronTexts,
) : DialogTopicProvider {

  override val pinned = true

  override val order = 7

  override fun owns(topicId: Int): Boolean {
    return Topics.owns(Topics.PATRON, topicId)
  }

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    if (speaker.occupation.id != PatronTexts.PRIEST || patrons.of(speaker.settlement) == null) return emptyList()

    return listOf(ConversationOption(Topics.PATRON + ASK, TextRef(ASK_KEY)))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    if (speaker.occupation.id != PatronTexts.PRIEST) return null
    val patron = patrons.of(speaker.settlement) ?: return null

    val slots = texts.slotsOf(patron)
    val key = if (patron.sacredSpecies != null) ANSWER_KEY else ANSWER_NO_BEAST_KEY

    return ConversationNode(TextRef(key, slots), emptyList())
  }

  private companion object {
    const val ASK = 1

    const val ASK_KEY = "TALK_PATRON_ASK"
    const val ANSWER_KEY = "TALK_PATRON_ANSWER"
    const val ANSWER_NO_BEAST_KEY = "TALK_PATRON_ANSWER_NO_BEAST"
  }
}
