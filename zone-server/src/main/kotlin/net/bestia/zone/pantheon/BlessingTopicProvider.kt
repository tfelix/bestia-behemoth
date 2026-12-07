package net.bestia.zone.pantheon

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.pantheon.PatronBlessings.Outcome
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import org.springframework.stereotype.Component

/** A town priest blesses a master in the name of the town's god, for free, once a Bestia day. */
@Component
class BlessingTopicProvider(
  private val patrons: TownPatrons,
  private val texts: PatronTexts,
  private val blessings: PatronBlessings,
  private val honor: HonorService,
  private val world: WorldView,
  private val masters: MasterEntityResolver,
) : DialogTopicProvider {

  override val pinned = true

  override val order = 4

  override fun owns(topicId: Int): Boolean {
    return Topics.owns(Topics.BLESSING, topicId)
  }

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    if (speaker.occupation.id != PatronTexts.PRIEST || patrons.of(speaker.settlement) == null) return emptyList()

    return listOf(ConversationOption(Topics.BLESSING + ASK, TextRef(ASK_KEY)))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    if (speaker.occupation.id != PatronTexts.PRIEST) return null
    val patron = patrons.of(speaker.settlement) ?: return null

    val key = world.modify(asker.entityId) {
      val master = masters.masterEntityOf(this, asker.entityId) ?: return@modify null
      if (honor.isUnfriendly(this, master, speaker.settlement, speaker.identity)) return@modify REFUSED_KEY

      when (blessings.bless(this, master, speaker.settlement)) {
        Outcome.BLESSED -> GIVEN_KEY
        Outcome.BLESSED_FOR_FEAST -> GIVEN_FEAST_KEY
        Outcome.ALREADY_TODAY -> ALREADY_KEY
        Outcome.IN_FAVOUR -> IN_FAVOUR_KEY
        Outcome.NO_GOD -> null
      }
    } ?: return null

    return ConversationNode(TextRef(key, texts.slotsOf(patron)), emptyList())
  }

  private companion object {
    const val ASK = 1

    const val ASK_KEY = "TALK_BLESSING_ASK"
    const val GIVEN_KEY = "TALK_BLESSING_GIVEN"
    const val GIVEN_FEAST_KEY = "TALK_BLESSING_GIVEN_FEAST"
    const val ALREADY_KEY = "TALK_BLESSING_ALREADY"
    const val IN_FAVOUR_KEY = "TALK_BLESSING_IN_FAVOUR"
    const val REFUSED_KEY = "TALK_BLESSING_REFUSED"
  }
}
