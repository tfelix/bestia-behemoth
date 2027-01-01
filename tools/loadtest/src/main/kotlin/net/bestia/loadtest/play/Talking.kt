package net.bestia.loadtest.play

import net.bestia.protocol.ConversationChoiceCmsgProto.ConversationChoiceCMSG
import net.bestia.protocol.ConversationSmsgProto.ConversationSMSG
import net.bestia.protocol.ConversationSmsgProto.OptionKind
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.protocol.Vec3OuterClass.Vec3
import java.util.concurrent.ThreadLocalRandom

/** Walks up to townspeople and asks them a few things. */
class Talking(
  private val avatar: Avatar,
  private val town: Vec3,
  private val fleet: FleetKnowledge,
  private val counters: ActivityCounters
) : Activity {

  override fun act() {
    val person = avatar.seen.near(avatar.tile, SIGHT) { it.isTalker && !fleet.isMerchant(it.id) }.take(CHOICE).randomOrNull()
    if (person == null) {
      counters.count("talk: nobody around")
      avatar.strollAround(town, STROLL_RADIUS)
      return
    }
    if (!avatar.approach(person, TALK_WITHIN)) {
      counters.count("talk: not reached")
      avatar.strollAround(town, STROLL_RADIUS)
      return
    }
    val greeting = avatar.interactWith(person, MessageCase.CONVERSATION, MessageCase.SHOP_OFFER) ?: return
    fleet.remember(person.id, isMerchant = greeting.hasShopOffer())
    if (greeting.hasConversation()) {
      counters.count("talk: conversations")
      converse(person, greeting.conversation)
      avatar.endTalk(person)
    }
  }

  private fun converse(person: SeenEntity, greeting: ConversationSMSG) {
    var said = greeting
    repeat(ThreadLocalRandom.current().nextInt(1, MOST_QUESTIONS + 1)) {
      Thread.sleep(ThreadLocalRandom.current().nextLong(READING_MILLIS, 2 * READING_MILLIS))
      val question = said.optionsList.filter { it.kind == OptionKind.TALK || it.kind == OptionKind.BACK }.randomOrNull() ?: return
      val answer = avatar.ask(MessageCase.CONVERSATION) {
        conversationChoice = ConversationChoiceCMSG.newBuilder().setEntityId(person.id).setTopicId(question.topicId).build()
      } ?: return
      counters.count("talk: questions")
      said = answer.conversation
    }
  }

  private companion object {
    const val SIGHT = 60.0
    const val CHOICE = 12
    const val STROLL_RADIUS = 30L

    /** The zone lets people talk within 10 m; closer, because the person walks on. */
    const val TALK_WITHIN = 7
    const val MOST_QUESTIONS = 4
    const val READING_MILLIS = 1_500L
  }
}
