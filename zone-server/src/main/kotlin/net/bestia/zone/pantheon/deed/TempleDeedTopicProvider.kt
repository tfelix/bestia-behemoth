package net.bestia.zone.pantheon.deed

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.pantheon.PatronTexts
import net.bestia.zone.pantheon.TempleRequests
import net.bestia.zone.pantheon.TownPatrons
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.Asker
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.DialogTopicProvider
import net.bestia.zone.townsfolk.conversation.OptionKind
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.Topics
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** While its temple asks for its god's good, a town priest tells which deeds the god takes instead, and counts them. */
@Component
class TempleDeedTopicProvider(
  private val patrons: TownPatrons,
  private val texts: PatronTexts,
  private val requests: TempleRequests,
  private val deeds: TempleDeeds,
  private val dens: TempleDens,
  private val world: WorldView,
  private val masters: MasterEntityResolver,
  private val config: QuestgenConfig,
) : DialogTopicProvider {

  override val pinned = true

  override val order = 6

  override fun owns(topicId: Int): Boolean {
    return Topics.owns(Topics.TEMPLE_DEED, topicId)
  }

  override fun rootOptions(speaker: Speaker): List<ConversationOption> {
    if (speaker.occupation.id != PatronTexts.PRIEST || requests.openOf(speaker.settlement) == null) return emptyList()

    return listOf(ConversationOption(Topics.TEMPLE_DEED + ASK, TextRef(ASK_KEY)))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    if (speaker.occupation.id != PatronTexts.PRIEST) return null
    val patron = patrons.of(speaker.settlement) ?: return null
    val (masterEntityId, masterId) = masterOf(asker) ?: return null
    val town = speaker.settlement
    val good = requests.openOf(town)?.plan?.seed?.need?.itemId
    val slots = texts.slotsOf(patron) + listOfNotNull(good?.let { SLOT_ITEM to TextArg.Item(it) })
    if (good == null) return ConversationNode(TextRef(FULL_KEY, slots), emptyList())

    return when (Topics.localOf(Topics.TEMPLE_DEED, topicId)) {
      ASK -> deedsOf(masterId, town, slots)
      TELL_HUNT -> {
        val units = deeds.tellHunts(masterId, masterEntityId, town)
        val key = if (units > 0) HUNT_COUNTED_KEY else FULL_KEY
        ConversationNode(TextRef(key, slots + (SLOT_AMOUNT to TextArg.Number(units.toLong()))), emptyList())
      }
      else -> null
    }
  }

  private fun deedsOf(masterId: Long, town: Int, slots: Map<String, TextArg>): ConversationNode {
    if (!dens.isTroubling(town)) return ConversationNode(TextRef(NO_DEED_KEY, slots), emptyList())

    val hunt = slots + mapOf(
      SLOT_KILLS to TextArg.Number(config.templeHuntKills.toLong()),
      SLOT_UNITS to TextArg.Number(config.templeHuntUnits.toLong()),
    )
    val options = listOfNotNull(
      ConversationOption(Topics.TEMPLE_DEED + TELL_HUNT, TextRef(TELL_HUNT_KEY), OptionKind.ACTION)
        .takeIf { deeds.hasHuntsToTell(masterId, town) },
    )

    return ConversationNode(TextRef(HUNT_KEY, hunt), options)
  }

  private fun masterOf(asker: Asker): Pair<EntityId, Long>? {
    return world.read {
      val master = masters.masterEntityOf(this, asker.entityId) ?: return@read null
      get(master, Master::class)?.masterId?.let { master to it }
    }
  }

  private companion object {
    const val ASK = 1
    const val TELL_HUNT = 2

    const val ASK_KEY = "TALK_TEMPLE_DEED_ASK"
    const val HUNT_KEY = "TALK_TEMPLE_DEED_HUNT"
    const val NO_DEED_KEY = "TALK_TEMPLE_DEED_NO_DEED"
    const val TELL_HUNT_KEY = "TALK_TEMPLE_DEED_TELL_HUNT"
    const val HUNT_COUNTED_KEY = "TALK_TEMPLE_DEED_HUNT_COUNTED"
    const val FULL_KEY = "TALK_TEMPLE_DEED_FULL"

    const val SLOT_ITEM = "item"
    const val SLOT_AMOUNT = "amount"
    const val SLOT_KILLS = "kills"
    const val SLOT_UNITS = "units"
  }
}
