package net.bestia.zone.pantheon.deed

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.pantheon.PatronTexts
import net.bestia.zone.pantheon.TempleRequests
import net.bestia.zone.pantheon.TempleTowns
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
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/**
 * While a temple asks for its god's good, its priest tells which deeds the god takes instead, and counts them. The
 * priests of the temples near it take the good in its name, and every other priest takes its letter.
 */
@Component
class TempleDeedTopicProvider(
  private val patrons: TownPatrons,
  private val texts: PatronTexts,
  private val requests: TempleRequests,
  private val deeds: TempleDeeds,
  private val dens: TempleDens,
  private val temples: TempleTowns,
  private val worldService: WorldService,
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
    // A letter may go to any other temple, so every priest listens while any temple asks.
    if (speaker.occupation.id != PatronTexts.PRIEST || requests.openTowns().isEmpty()) return emptyList()

    return listOf(ConversationOption(Topics.TEMPLE_DEED + ASK, TextRef(ASK_KEY)))
  }

  override fun nodeFor(asker: Asker, speaker: Speaker, topicId: Int): ConversationNode? {
    if (speaker.occupation.id != PatronTexts.PRIEST) return null
    val patron = patrons.of(speaker.settlement) ?: return null
    val (masterEntityId, masterId) = masterOf(asker) ?: return null
    val town = speaker.settlement
    val slots = texts.slotsOf(patron)
    val local = Topics.localOf(Topics.TEMPLE_DEED, topicId)

    return when {
      local == ASK -> deedsOf(masterId, masterEntityId, town, slots)
      local == TELL_HUNT -> {
        val units = deeds.tellHunts(masterId, masterEntityId, town)
        counted(units, HUNT_COUNTED_KEY, goodOf(town), slots)
      }
      local == TAKE_LETTER -> {
        val key = if (deeds.giveLetter(masterId, masterEntityId, town)) LETTER_GIVEN_KEY else FULL_KEY
        val units = TextArg.Number(config.templeLetterUnits.toLong())
        ConversationNode(TextRef(key, slots + itemSlot(goodOf(town)) + (SLOT_UNITS to units)), emptyList())
      }
      local >= DELIVER -> {
        val from = local - DELIVER
        val units = deeds.deliverLetter(masterId, masterEntityId, from, town)
        counted(units, DELIVERED_KEY, goodOf(from), slots + townSlot(from))
      }
      local >= BRING -> {
        val home = local - BRING
        val units = deeds.bringGoods(masterId, masterEntityId, home, town)
        counted(units, BROUGHT_KEY, goodOf(home), slots + townSlot(home))
      }
      else -> null
    }
  }

  private fun deedsOf(masterId: Long, masterEntityId: EntityId, town: Int, slots: Map<String, TextArg>): ConversationNode {
    val bring = deeds.askingNeighboursOf(town).filter { home -> holds(masterEntityId, goodOf(home)) }.map { home ->
      ConversationOption(Topics.TEMPLE_DEED + BRING + home, TextRef(BRING_KEY, itemSlot(goodOf(home)) + townSlot(home)), OptionKind.ACTION)
    }
    val deliver = deeds.lettersFor(masterId, town).map { from ->
      ConversationOption(Topics.TEMPLE_DEED + DELIVER + from, TextRef(DELIVER_KEY, mapOf(townSlot(from))), OptionKind.ACTION)
    }
    val forOthers = bring + deliver
    val good = goodOf(town)
      ?: return ConversationNode(TextRef(if (bring.isEmpty()) LETTERS_KEY else FOR_NEIGHBOUR_KEY, slots), forOthers)
    val takeLetter = ConversationOption(Topics.TEMPLE_DEED + TAKE_LETTER, TextRef(TAKE_LETTER_KEY), OptionKind.ACTION)
      .takeUnless { deeds.carriesLetterOf(masterId, town) }

    val asking = slots + itemSlot(good) + (SLOT_NEIGHBOURS to TextArg.Name(neighbourNamesOf(town)))
    if (!dens.isTroubling(town)) return ConversationNode(TextRef(NO_HUNT_KEY, asking), listOfNotNull(takeLetter) + forOthers)

    val hunt = asking + mapOf(
      SLOT_KILLS to TextArg.Number(config.templeHuntKills.toLong()),
      SLOT_UNITS to TextArg.Number(config.templeHuntUnits.toLong()),
    )
    val tell = ConversationOption(Topics.TEMPLE_DEED + TELL_HUNT, TextRef(TELL_HUNT_KEY), OptionKind.ACTION)
      .takeIf { deeds.hasHuntsToTell(masterId, town) }

    return ConversationNode(TextRef(HUNT_KEY, hunt), listOfNotNull(tell, takeLetter) + forOthers)
  }

  private fun counted(units: Int, key: String, good: Long?, slots: Map<String, TextArg>): ConversationNode {
    if (units <= 0 || good == null) return ConversationNode(TextRef(FULL_KEY, slots), emptyList())

    return ConversationNode(TextRef(key, slots + itemSlot(good) + (SLOT_AMOUNT to TextArg.Number(units.toLong()))), emptyList())
  }

  private fun goodOf(town: Int): Long? {
    return requests.openOf(town)?.plan?.seed?.need?.itemId
  }

  private fun holds(masterEntityId: EntityId, good: Long?): Boolean {
    good ?: return false

    return world.read { get(masterEntityId, Inventory::class)?.getItems().orEmpty().any { it.itemId == good && it.isStackable } }
  }

  private fun neighbourNamesOf(town: Int): String {
    return temples.neighboursOf(town, config.templeNeighbours).mapNotNull(::nameOf).joinToString(", ")
  }

  private fun townSlot(town: Int): Pair<String, TextArg> {
    return SLOT_TOWN to TextArg.Name(nameOf(town).orEmpty())
  }

  private fun itemSlot(good: Long?): Map<String, TextArg> {
    return listOfNotNull(good?.let { SLOT_ITEM to TextArg.Item(it) }).toMap()
  }

  private fun nameOf(town: Int): String? {
    return ChronicleNames.placeOf(worldService.generated.world.chronicle, town)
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
    const val TAKE_LETTER = 3

    /** Followed by the index of the town the goods are for. */
    const val BRING = 1_000

    /** Followed by the index of the town whose letter it is. */
    const val DELIVER = 50_000

    const val ASK_KEY = "TALK_TEMPLE_DEED_ASK"
    const val HUNT_KEY = "TALK_TEMPLE_DEED_HUNT"
    const val NO_HUNT_KEY = "TALK_TEMPLE_DEED_NO_DEED"
    const val FOR_NEIGHBOUR_KEY = "TALK_TEMPLE_DEED_FOR_NEIGHBOUR"
    const val TELL_HUNT_KEY = "TALK_TEMPLE_DEED_TELL_HUNT"
    const val HUNT_COUNTED_KEY = "TALK_TEMPLE_DEED_HUNT_COUNTED"
    const val BRING_KEY = "TALK_TEMPLE_DEED_BRING"
    const val BROUGHT_KEY = "TALK_TEMPLE_DEED_BROUGHT"
    const val FULL_KEY = "TALK_TEMPLE_DEED_FULL"
    const val LETTERS_KEY = "TALK_TEMPLE_DEED_LETTERS"
    const val TAKE_LETTER_KEY = "TALK_TEMPLE_DEED_TAKE_LETTER"
    const val LETTER_GIVEN_KEY = "TALK_TEMPLE_DEED_LETTER_GIVEN"
    const val DELIVER_KEY = "TALK_TEMPLE_DEED_DELIVER"
    const val DELIVERED_KEY = "TALK_TEMPLE_DEED_DELIVERED"

    const val SLOT_ITEM = "item"
    const val SLOT_AMOUNT = "amount"
    const val SLOT_KILLS = "kills"
    const val SLOT_UNITS = "units"
    const val SLOT_TOWN = "town"
    const val SLOT_NEIGHBOURS = "neighbours"
  }
}
