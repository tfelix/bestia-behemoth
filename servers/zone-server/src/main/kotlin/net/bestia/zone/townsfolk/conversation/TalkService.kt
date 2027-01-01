package net.bestia.zone.townsfolk.conversation

import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.Deeds
import net.bestia.zone.entity.observe.WorldTarget
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto
import net.bestia.zone.economy.shop.MerchantStock
import net.bestia.zone.economy.shop.ShopCounter
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * Talking to somebody: the checks, and the one place a [ConversationSMSG] is sent.
 *
 * Split from [ConversationService], which decides *what* is said. This decides whether it may be said
 * at all - the same split `DialogService` makes against the definition registry, and it is what lets
 * the node logic be tested without a session or a world.
 */
@Service
class TalkService(
  private val speakers: SpeakerResolver,
  private val conversation: ConversationService,
  private val merchants: MerchantStock,
  private val shops: ShopCounter,
  private val world: WorldView,
  private val out: OutMessageProcessor,
  private val reception: HonorReception,
  private val counters: List<ServiceCounter>,
  private val deeds: Deeds = Deeds.NONE,
  private val written: List<WrittenSpeakers> = emptyList(),
) {

  /**
   * A merchant at work is asked for their counter rather than for a chat; the shop window offers the chat. Anybody
   * else who serves at a counter, like a postmaster, is asked for theirs the same way.
   */
  fun open(accountId: AccountId, actor: EntityId, target: EntityId) {
    if (answeredInWriting(accountId, actor, target, Topics.ROOT)) return
    val speaker = reachableSpeaker(accountId, actor, target) ?: return
    tellObservers(actor, speaker)
    if (servedAtCounter(accountId, actor, speaker)) return
    if (counters.any { it.serve(accountId, speaker) }) return

    answer(accountId, actor, speaker, coldShoulder(actor, speaker) ?: conversation.open(speaker, Asker(accountId, actor)))
  }

  /** Whoever [target] is, if they are a townsperson in talking range; else the player is told why not. */
  fun speakerInReach(accountId: AccountId, actor: EntityId, target: EntityId): Speaker? {
    return reachableSpeaker(accountId, actor, target)
  }

  fun choose(accountId: AccountId, actor: EntityId, target: EntityId, topicId: Int) {
    if (answeredInWriting(accountId, actor, target, topicId)) return
    val speaker = reachableSpeaker(accountId, actor, target) ?: return

    val node = coldShoulder(actor, speaker) ?: conversation.nodeFor(Asker(accountId, actor), speaker, topicId)
    answer(accountId, actor, speaker, node)
  }

  /** The player closed the conversation or walked away from it. */
  fun end(actor: EntityId, target: EntityId) {
    world.post { Attention.release(this, target, actor) }
  }

  /** @return true when [target] is a written character, whose own slice answers or who is out of range */
  private fun answeredInWriting(accountId: AccountId, actor: EntityId, target: EntityId, topicId: Int): Boolean {
    val speakers = written.firstOrNull { it.knows(target) } ?: return false
    if (isInReach(accountId, actor, target)) {
      world.post { Attention.give(this, target, actor) }
      speakers.answer(accountId, target, topicId)
    }

    return true
  }

  /** Posted to the tick, where the observers may change what they count. */
  private fun tellObservers(actor: EntityId, speaker: Speaker) {
    if (!deeds.areHeard) {
      return
    }
    // To the person, and to the town: some words are for anybody who lives there.
    val talkedTo = listOf(WorldTarget.townsfolk(speaker.identity), WorldTarget.settlement(speaker.settlement))
      .map { DeedFact(actor, DeedFact.Deed.TALKED_TO, it) }
    world.post { talkedTo.forEach { deed -> deeds.report(this, deed) } }
  }

  private fun coldShoulder(actor: EntityId, speaker: Speaker): ConversationNode? {
    return world.read { reception.coldShoulder(this, actor, speaker) }
  }

  private fun servedAtCounter(accountId: AccountId, actor: EntityId, speaker: Speaker): Boolean {
    val counter = merchants.counterOf(speaker.entityId, speaker.merchant) ?: return false

    return shops.isOpen(counter) && shops.open(accountId, actor, counter) == null
  }

  /**
   * Range is re-checked on **every** step, not only on the first.
   *
   * A conversation holds no state, so there is nothing to expire when a player walks off - and without
   * this they could open a conversation, walk across the town and keep asking questions. The entity id
   * on the wire is what makes it cheap: the server re-resolves both ends each time anyway.
   */
  private fun reachableSpeaker(accountId: AccountId, actor: EntityId, target: EntityId): Speaker? {
    val speaker = speakers.of(target)
    if (speaker == null) {
      // Not a townsperson. An honest client only offers this on somebody who can talk, so this is a
      // stale id or a hand-built message - neither is worth a code the player would have to read.
      LOG.debug { "Account $accountId tried to talk to $target, which is nobody" }
      return null
    }

    return speaker.takeIf { isInReach(accountId, actor, target) }
  }

  /** Tells the player when it is not. */
  private fun isInReach(accountId: AccountId, actor: EntityId, target: EntityId): Boolean {
    if (withinReach(actor, target)) return true
    out.sendToPlayer(accountId, OperationErrorSMSG(OperationErrorProto.OpError.TALK_OUT_OF_RANGE))

    return false
  }

  private fun answer(accountId: AccountId, actor: EntityId, speaker: Speaker, node: ConversationNode?) {
    if (node == null) {
      LOG.debug { "${speaker.identity} has nothing to say to topic asked by $accountId" }
      // The window closed on the click, and nothing opens it again.
      end(actor, speaker.entityId)
      return
    }

    world.post { Attention.give(this, speaker.entityId, actor) }

    out.sendToPlayer(accountId, ConversationSMSG(speaker.entityId, speaker.name, node))
  }

  private fun withinReach(one: EntityId, other: EntityId): Boolean {
    return world.read {
      val onePos = get(one, Position::class)?.toVec3L() ?: return@read false
      val otherPos = get(other, Position::class)?.toVec3L() ?: return@read false

      onePos.distance(otherPos) <= MAX_TALK_RANGE
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /**
     * `TradeService.MAX_TRADE_RANGE`, and for its reasons: `Vec3L.distance` is horizontal and truncates,
     * so this errs lenient and ignores height. Not shared as a constant because the two are allowed to
     * diverge - you can shout further than you can hand somebody a sword.
     */
    const val MAX_TALK_RANGE = 10L
  }
}
