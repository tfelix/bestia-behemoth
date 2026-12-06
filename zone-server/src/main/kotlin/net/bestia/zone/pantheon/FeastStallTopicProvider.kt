package net.bestia.zone.pantheon

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.OptionKind
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import org.springframework.stereotype.Component

/** While the town keeps its god's feast, its priest keeps the feast stall. */
@Component
class FeastStallTopicProvider(
  private val stall: FeastStall,
  private val world: WorldView,
) : DialogTopicProvider {

  override val pinned = true

  override val order = 3

  override fun owns(topicId: Int): Boolean {
    return Topics.owns(Topics.FEAST_STALL, topicId)
  }

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    if (speaker.occupation.id != PatronTexts.PRIEST || !stall.isOpen(speaker.settlement)) return emptyList()

    return listOf(ConversationOption(Topics.FEAST_STALL + ASK, TextRef(ASK_KEY), OptionKind.ACTION))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    if (speaker.occupation.id != PatronTexts.PRIEST) return null

    val refusal = world.modify(asker.entityId) { stall.openFor(this, asker.entityId, speaker.entityId, speaker.settlement) }
    val key = if (refusal == null) OPENED_KEY else CLOSED_KEY

    return ConversationNode(TextRef(key), emptyList())
  }

  private companion object {
    const val ASK = 1

    const val ASK_KEY = "TALK_FEAST_STALL_ASK"
    const val OPENED_KEY = "TALK_FEAST_STALL_OPENED"
    const val CLOSED_KEY = "TALK_FEAST_STALL_CLOSED"
  }
}
