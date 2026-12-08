package net.bestia.zone.pantheon

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.pantheon.TempleOfferings.Outcome
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.OptionKind
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import net.bestia.zone.townsfolk.knowledge.HistoryKnowledge
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component

/**
 * A town priest takes offerings for the town's god: one option per thing the asker could lay down, one piece each.
 * While a forgotten god's shrine nearby stands again, the priest also takes that god's good in its name.
 */
@Component
class OfferingTopicProvider(
  private val patrons: TownPatrons,
  private val texts: PatronTexts,
  private val offerings: TempleOfferings,
  private val calendar: FeastCalendar,
  private val clock: BestiaClock,
  private val world: WorldView,
  private val masters: MasterEntityResolver,
  private val forgottenGods: ForgottenGodOfferings,
) : DialogTopicProvider {

  override val pinned = true

  override val order = 5

  override fun owns(topicId: Int): Boolean {
    return Topics.owns(Topics.OFFERING, topicId)
  }

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    if (speaker.occupation.id != PatronTexts.PRIEST || patrons.of(speaker.settlement) == null) return emptyList()

    return listOf(ConversationOption(Topics.OFFERING + ASK, TextRef(ASK_KEY)))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    if (speaker.occupation.id != PatronTexts.PRIEST) return null
    val patron = patrons.of(speaker.settlement) ?: return null
    val slots = texts.slotsOf(patron)
    val local = Topics.localOf(Topics.OFFERING, topicId)
    if (local == REMEMBER) return remember(asker, speaker.settlement, slots)
    val forgotten = if (local == ASK) forgottenGods.wantedAt(speaker.settlement) else null

    return world.modify(asker.entityId) {
      val master = masters.masterEntityOf(this, asker.entityId) ?: return@modify null
      when {
        local == ASK -> choices(offerings.offerable(this, master), forgotten, speaker.settlement, slots)
        local >= GIVE -> answer(offerings.offer(this, master, speaker.settlement, (local - GIVE).toLong()), slots)
        else -> null
      }
    }
  }

  private fun choices(
    offerable: List<Long>,
    forgotten: ForgottenGodOfferings.Wanted?,
    settlement: Int,
    slots: Map<String, TextArg>,
  ): ConversationNode {
    if (offerable.isEmpty() && forgotten == null) return ConversationNode(TextRef(NOTHING_KEY, slots), emptyList())

    val feast = calendar.isPatronFeast(settlement, clock.now().absoluteDay.toLong())
    val remember = forgotten?.let {
      val text = TextRef(REMEMBER_KEY, forgottenSlots(it.deity, settlement) + mapOf(SLOT_ITEM to TextArg.Item(it.itemId)))
      ConversationOption(Topics.OFFERING + REMEMBER, text, OptionKind.ACTION)
    }
    val options = offerable.take(MAX_CHOICES).map {
      ConversationOption(Topics.OFFERING + GIVE + it.toInt(), TextRef(GIVE_KEY, mapOf(SLOT_ITEM to TextArg.Item(it))), OptionKind.ACTION)
    }

    return ConversationNode(TextRef(if (feast) WHAT_FEAST_KEY else WHAT_KEY, slots), listOfNotNull(remember) + options)
  }

  /** The asker hands over all they carry of what the forgotten god still wants here. Off the tick. */
  private fun remember(asker: Asker, settlement: Int, slots: Map<String, TextArg>): ConversationNode? {
    val wanted = forgottenGods.wantedAt(settlement) ?: return null
    val (master, masterId) = world.read {
      masters.masterEntityOf(this, asker.entityId)?.let { master -> get(master, Master::class)?.let { master to it.masterId } }
    } ?: return null
    val offered = forgottenGods.offer(masterId, master, settlement) ?: return null
    val key = when {
      offered.given == 0 -> NOT_HELD_KEY
      offered.remembered -> REMEMBERED_ALL_KEY
      else -> REMEMBERED_KEY
    }

    return ConversationNode(TextRef(key, slots + forgottenSlots(wanted.deity, settlement)), emptyList())
  }

  private fun forgottenSlots(deity: Int, settlement: Int): Map<String, TextArg> {
    val name = patrons.godNameOf(deity, settlement)?.let { TextArg.Name(it) } ?: TextArg.Token(HistoryKnowledge.UNKNOWN_DEITY)

    return mapOf(SLOT_FORGOTTEN to name)
  }

  private fun answer(outcome: Outcome, slots: Map<String, TextArg>): ConversationNode? {
    val key = when (outcome) {
      is Outcome.Scored -> if (outcome.favoured) SCORED_FAVOURED_KEY else SCORED_KEY
      Outcome.KeptCustom -> KEPT_KEY
      Outcome.Accepted -> ACCEPTED_KEY
      Outcome.NotHeld -> NOT_HELD_KEY
      Outcome.NoGod -> return null
    }
    val points = (outcome as? Outcome.Scored)?.let { mapOf(SLOT_POINTS to TextArg.Number(it.points)) }.orEmpty()

    return ConversationNode(TextRef(key, slots + points), emptyList())
  }

  private companion object {
    const val ASK = 1
    const val REMEMBER = 2

    /** Followed by the item id offered. */
    const val GIVE = 1_000

    /** A dialog with more options than this no longer fits the window. */
    const val MAX_CHOICES = 12

    const val ASK_KEY = "TALK_OFFERING_ASK"
    const val WHAT_KEY = "TALK_OFFERING_WHAT"
    const val WHAT_FEAST_KEY = "TALK_OFFERING_WHAT_FEAST"
    const val NOTHING_KEY = "TALK_OFFERING_NOTHING"
    const val GIVE_KEY = "TALK_OFFERING_GIVE"
    const val SCORED_KEY = "TALK_OFFERING_SCORED"
    const val SCORED_FAVOURED_KEY = "TALK_OFFERING_SCORED_FAVOURED"
    const val KEPT_KEY = "TALK_OFFERING_KEPT"
    const val ACCEPTED_KEY = "TALK_OFFERING_ACCEPTED"
    const val NOT_HELD_KEY = "TALK_OFFERING_NOT_HELD"
    const val REMEMBER_KEY = "TALK_OFFERING_REMEMBER"
    const val REMEMBERED_KEY = "TALK_OFFERING_REMEMBERED"
    const val REMEMBERED_ALL_KEY = "TALK_OFFERING_REMEMBERED_ALL"

    const val SLOT_ITEM = "item"
    const val SLOT_POINTS = "points"
    const val SLOT_FORGOTTEN = "forgotten"
  }
}
