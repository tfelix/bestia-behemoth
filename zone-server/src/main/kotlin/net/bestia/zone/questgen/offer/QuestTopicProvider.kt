package net.bestia.zone.questgen.offer

import net.bestia.worldgen.pop.Kinship
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.fact.FactService
import net.bestia.zone.fact.FactSource
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.heirloom.HeirloomItems
import net.bestia.zone.questgen.ending.HeirloomReturns
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.ending.QuestReturns
import net.bestia.zone.questgen.text.NewsOfferTextSource
import net.bestia.zone.treasure.Relics
import net.bestia.zone.util.EntityId
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.text.TextSubject
import net.bestia.zone.text.WorldTexts
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.OptionKind
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import org.springframework.stereotype.Component

/**
 * A townsperson a quest starts with speaks of it and lets the player take it. In a town that wants its artifact
 * back, the heads of the households take it from the master who brings it. Whoever the town will not talk to at
 * all never gets this far: the cold shoulder comes before every topic.
 */
@Component
class QuestTopicProvider(
  private val offers: QuestOffers,
  private val awaited: AwaitedRelics,
  private val sessions: ConnectionInfoService,
  private val jobs: AsyncJobExecutor,
  private val out: OutMessageProcessor,
  private val returns: QuestReturns,
  private val heirloomReturns: HeirloomReturns,
  private val heirloomItems: HeirloomItems,
  private val relics: Relics,
  private val world: WorldView,
  private val texts: WorldTexts,
  private val facts: FactService,
  private val config: QuestgenConfig,
  private val masters: MasterEntityResolver = MasterEntityResolver(sessions),
) : DialogTopicProvider {

  override val pinned = true

  override val order = 3

  override fun owns(topicId: Int): Boolean {
    return Topics.owns(Topics.QUEST, topicId)
  }

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    val tell = offerOf(speaker)?.let { ConversationOption(Topics.QUEST + TELL, TextRef(ASK_KEY)) }
    val bringHome = awaitedBy(speaker).firstOrNull()?.let {
      ConversationOption(Topics.QUEST + BRING_HOME, TextRef(BRING_HOME_KEY, mapOf(ARTIFACT_ARG to it.name)), OptionKind.ACTION)
    }

    val bringHeirloom = heirloomAwaitedBy(speaker)?.let {
      ConversationOption(Topics.QUEST + BRING_HEIRLOOM, lineOf(it, BRING_SUFFIX), OptionKind.ACTION)
    }

    return listOfNotNull(tell, bringHome, bringHeirloom)
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    val local = Topics.localOf(Topics.QUEST, topicId)
    if (local == BRING_HOME) {
      return awaitedBy(speaker).takeIf { it.isNotEmpty() }?.let { takeBack(asker, speaker.settlement, it) }
    }
    if (local == BRING_HEIRLOOM) {
      return heirloomAwaitedBy(speaker)?.let { takeHeirloomBack(asker, speaker.identity, it) }
    }

    val offer = offerOf(speaker) ?: return null

    return when (local) {
      TELL -> {
        if (hasDone(asker, offer)) {
          return ConversationNode(lineOf(offer, DONE_SUFFIX), emptyList())
        }
        facts.learnAsPlayed(asker.accountId, offer.clue, FactSource.TOWNSFOLK)
        ConversationNode(
          offerLineOf(offer),
          listOf(ConversationOption(Topics.QUEST + ACCEPT, acceptLineOf(offer), OptionKind.ACTION)),
        )
      }

      ACCEPT -> {
        accept(asker, offer)
        ConversationNode(lineOf(offer, ACCEPTED_SUFFIX), emptyList())
      }

      else -> null
    }
  }

  /**
   * The conversation runs on the tick, so the log is written by a job. The new quest reaches the player as a log
   * update, a refusal as an error.
   */
  private fun accept(asker: Asker, offer: QuestOffers.Offer) {
    val masterId = sessions.activeMasters()[asker.accountId] ?: return

    jobs.submit(masterId) {
      offers.accept(masterId, offer.planId)?.let { refusal -> out.sendToPlayer(asker.accountId, OperationErrorSMSG(refusal)) }
    }
  }

  /**
   * The town thanks whoever carries one of its artifacts, and waits on for anybody else. The bag is read here on the
   * tick; taking the artifact out of it is a job, and its refusal reaches the player as an error.
   */
  private fun takeBack(asker: Asker, town: Int, awaited: List<AwaitedRelics.Awaited>): ConversationNode {
    val masterEntityId = masters.selectedMasterEntityOf(asker.accountId)
    val carried = masterEntityId?.let { relicCarriedBy(it, awaited) }
    val master = masterEntityId?.let { id -> world.read { get(id, Master::class) } }
    if (masterEntityId == null || carried == null || master == null) {
      return ConversationNode(TextRef(STILL_WAITING_KEY, mapOf(ARTIFACT_ARG to awaited.first().name)), emptyList())
    }

    val doer = LivingChronicle.Doer(master.masterId, master.name)
    jobs.submit(doer.masterId) {
      val refusal = returns.handOver(doer, carried.uniqueId, town)
      if (refusal != null) {
        out.sendToPlayer(asker.accountId, OperationErrorSMSG(refusal))
      } else {
        world.post { get(masterEntityId, Inventory::class)?.take(carried.uniqueId, 1) }
      }
    }

    return ConversationNode(TextRef(HOME_AGAIN_KEY, mapOf(ARTIFACT_ARG to carried.name)), emptyList())
  }

  /** A quest each master does alone is offered once: who finished it hears thanks instead. */
  private fun hasDone(asker: Asker, offer: QuestOffers.Offer): Boolean {
    val masterEntityId = masters.selectedMasterEntityOf(asker.accountId) ?: return false

    return world.read { get(masterEntityId, KnownFacts::class)?.knows(QuestOffers.doneOf(offer.planId)) } == true
  }

  /**
   * The family thanks the master who carries what its soldier carried, and waits on for anybody else. As with an
   * artifact, the bag is read here and the hand-over is a job.
   */
  private fun takeHeirloomBack(asker: Asker, head: Long, offer: QuestOffers.Offer): ConversationNode {
    val masterEntityId = masters.selectedMasterEntityOf(asker.accountId)
    val fallen = offer.plan.seed.fallen
    val carried = masterEntityId?.let { id ->
      world.read {
        get(id, Inventory::class)?.getItems()?.firstOrNull { item ->
          !item.equipped && fallen != null && heirloomItems.remainsOf(item.uniqueId) == (fallen.site to fallen.order)
        }
      }
    }
    val masterId = sessions.activeMasters()[asker.accountId]
    if (masterEntityId == null || carried == null || masterId == null) {
      return ConversationNode(lineOf(offer, STILL_WAITING_SUFFIX), emptyList())
    }

    jobs.submit(masterId) {
      val refusal = heirloomReturns.handOver(masterId, carried.uniqueId, head)
      if (refusal != null) {
        out.sendToPlayer(asker.accountId, OperationErrorSMSG(refusal))
      } else {
        world.post { get(masterEntityId, Inventory::class)?.take(carried.uniqueId, 1) }
      }
    }

    return ConversationNode(lineOf(offer, HOME_SUFFIX), emptyList())
  }

  /** Only the head of a family takes its heirloom back. */
  private fun heirloomAwaitedBy(speaker: Speaker): QuestOffers.Offer? {
    if (speaker.member.kinship != Kinship.HEAD) {
      return null
    }

    return offers.heirloomOf(WorldTarget.townsfolk(speaker.identity))
  }

  /** A loose copy in the master's bag of an artifact the town awaits. Gear being worn is not handed over. */
  private class Carried(val uniqueId: Long, val name: TextArg)

  private fun relicCarriedBy(masterEntityId: EntityId, awaited: List<AwaitedRelics.Awaited>): Carried? {
    val nameOf = awaited.associate { it.artifact to it.name }

    return world.read {
      get(masterEntityId, Inventory::class)?.getItems()?.firstNotNullOfOrNull { item ->
        val name = relics.artifactOf(item.uniqueId)?.let(nameOf::get)
        if (item.equipped || name == null) null else Carried(item.uniqueId, name)
      }
    }
  }

  /**
   * The text written for this plan. News has none of its own: it uses one of the texts written ahead for its
   * kind of news, always the same one for one plan.
   */
  private fun offerLineOf(offer: QuestOffers.Offer): TextRef {
    val news = offer.plan.seed.news ?: return texts.attach(lineOf(offer, OFFER_SUFFIX), TextSubject.questOffer(offer.planId))
    val variant = (offer.planId % config.newsTextsPerKind).toInt()

    val line = lineOf(offer, "${OFFER_SUFFIX}_${news.kind.name}")
    val goesTo = line.args[NEWS_GOES_TO] ?: return line

    return texts.attach(line.copy(args = line.args + (NewsOfferTextSource.TOWN_ARG to goesTo)), TextSubject.newsOffer(news.kind.name, variant))
  }

  /** What is said about a quest is worded per kind of quest: each line is a twin of the title's key. */
  private fun lineOf(offer: QuestOffers.Offer, suffix: String): TextRef {
    val title = offer.plan.title

    return TextRef(title.key.replace(TITLE_SUFFIX, suffix), title.args)
  }

  /** The player's answer names the level, so they know what they take on before they say yes. */
  private fun acceptLineOf(offer: QuestOffers.Offer): TextRef {
    val line = lineOf(offer, ACCEPT_SUFFIX)

    return line.copy(args = line.args + (LEVEL_ARG to TextArg.Number(offer.plan.suggestedLevel.toLong())))
  }

  private fun offerOf(speaker: Speaker): QuestOffers.Offer? {
    return offers.at(WorldTarget.townsfolk(speaker.identity))
  }

  /** One voice per house speaks for the town, so not every child offers to take the artifact. */
  private fun awaitedBy(speaker: Speaker): List<AwaitedRelics.Awaited> {
    if (speaker.member.kinship != Kinship.HEAD) {
      return emptyList()
    }

    return awaited.awaitedIn(speaker.settlement)
  }

  private companion object {
    const val TELL = 1
    const val ACCEPT = 2
    const val BRING_HOME = 3
    const val BRING_HEIRLOOM = 4

    const val ASK_KEY = "QUESTGEN_TOPIC_ASK"
    const val BRING_HOME_KEY = "QUESTGEN_BRING_HOME"
    const val STILL_WAITING_KEY = "QUESTGEN_STILL_WAITING"
    const val HOME_AGAIN_KEY = "QUESTGEN_HOME_AGAIN"

    /** The arg of a news plan's title that names the town the news goes to. */
    const val NEWS_GOES_TO = "to"

    const val LEVEL_ARG = "level"
    const val ARTIFACT_ARG = "artifact"

    const val TITLE_SUFFIX = "_TITLE"
    const val OFFER_SUFFIX = "_OFFER"
    const val ACCEPT_SUFFIX = "_ACCEPT"
    const val ACCEPTED_SUFFIX = "_ACCEPTED"
    const val DONE_SUFFIX = "_DONE"
    const val BRING_SUFFIX = "_BRING"
    const val STILL_WAITING_SUFFIX = "_STILL_WAITING"
    const val HOME_SUFFIX = "_HOME"
  }
}
