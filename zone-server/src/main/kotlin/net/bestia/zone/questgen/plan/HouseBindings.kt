package net.bestia.zone.questgen.plan

import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.DynastyRecord
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactRef
import net.bestia.zone.heirloom.Heirlooms
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.townsfolk.knowledge.KnowledgeService
import net.bestia.zone.townsfolk.knowledge.LineageClaims
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/**
 * What an old house without an heir points at: a family that claims its blood, an heirloom with its mark, the tomb
 * of its founder, and the temple of the town it ruled from.
 */
@Component
class HouseBindings(
  private val worldService: WorldService,
  private val knowledge: KnowledgeService,
  private val landmarks: QuestLandmarks,
  private val heirlooms: Heirlooms,
  private val world: WorldView,
  private val items: ItemTemplateRegistry,
  private val config: QuestgenConfig,
) : SeedBindings {

  override val kinds = setOf(QuestSeed.Kind.HOUSE_CLAIM)

  /** @param last the ruler the house ended with */
  private class House(val record: DynastyRecord, val last: Int)

  override fun bindings(slot: BindSlot, seed: QuestSeed): List<Binding> {
    val house = houseOf(seed) ?: return emptyList()

    val binding = when (slot) {
      BindSlot.HOUSE_TELLER -> tellerOf(house)
      BindSlot.HOUSE_HEIRLOOM -> heirloomOf(house)
      BindSlot.FOUNDER_TOMB -> founderTombOf(house)
      BindSlot.SEAT_IDOL -> seatIdolOf(house)
      BindSlot.FOUNDER_RUBBING -> rubbingFor(house)
      else -> null
    }

    return listOfNotNull(binding)
  }

  override fun argsOf(seed: QuestSeed): Map<String, TextArg> {
    val house = houseOf(seed) ?: return emptyMap()
    val chronicle = chronicle()

    return listOfNotNull(
      ChronicleNames.houseOf(chronicle, house.record.index)?.let { ARG_HOUSE to TextArg.Name(it) },
      ChronicleNames.figureOf(chronicle, house.record.founder)?.let { ARG_FOUNDER to TextArg.Name(it) },
      ChronicleNames.figureOf(chronicle, house.last)?.let { ARG_LAST to TextArg.Name(it) },
    ).toMap() + landmarks.namedPlace(ARG_SEAT, house.record.seat)
  }

  /** A family near the town the house ruled from that says it comes down from the house. The nearest one tells. */
  private fun tellerOf(house: House): Binding? {
    val seatAt = landmarks.townAt(house.record.seat) ?: return null
    val claim = LineageClaims.TOPIC_BASE + house.record.index
    val (town, household) = landmarks.standingTowns().entries
      .sortedBy { (_, at) -> landmarks.distance(at, seatAt) }
      .firstNotNullOfOrNull { (town, _) -> knowledge.of(town).holdersOf(claim).firstOrNull()?.let { town to it } }
      ?: return null

    return Binding(
      target = WorldTarget.townsfolk(TownsfolkIdentity.of(town, household, HEAD_OF_HOUSEHOLD)),
      at = landmarks.standingTowns().getValue(town),
      args = landmarks.namedPlace(ARG_TOWN, town),
      teaches = listOf(FactRef(FactRef.Subject.FIGURE, house.last.toLong(), FactRef.Aspect.FATE)),
    )
  }

  /** A fallen soldier of a family that claims the house carried something with its mark. */
  private fun heirloomOf(house: House): Binding? {
    // The families are worked out from the settlement sites, which are built on the tick.
    val heirloom = world.read { heirlooms.all().firstOrNull { it.house == house.record.index } } ?: return null

    return Binding(
      target = heirloom.remains,
      at = heirloom.at,
      args = landmarks.namedPlace(ARG_NEAR, landmarks.nearestStandingTown(heirloom.at)),
      teaches = listOf(nameOf(house.record.founder)),
    )
  }

  private fun founderTombOf(house: House): Binding? {
    val founder = house.record.founder
    val tomb = landmarks.graveOf(founder) ?: return null

    return Binding(
      target = WorldTarget.grave(founder),
      at = tomb.at,
      args = landmarks.namedPlace(ARG_GRAVEYARD, tomb.settlement),
      teaches = listOf(nameOf(founder), FactRef(FactRef.Subject.FIGURE, founder.toLong(), FactRef.Aspect.FATE)),
    )
  }

  /** The temple of the house's seat. Where that town is gone, the nearest temple of the god it kept. */
  private fun seatIdolOf(house: House): Binding? {
    val chronicle = chronicle()
    val seat = house.record.seat
    val seatAt = landmarks.townAt(seat) ?: return null
    val god = chronicle.settlements[seat].patron
    val temples = landmarks.standingTowns().filterKeys { it in landmarks.templeTowns() }
    val town = seat.takeIf { it in temples }
      ?: temples.filterKeys { chronicle.settlements[it].patron == god }.minByOrNull { (_, at) -> landmarks.distance(at, seatAt) }?.key
      ?: return null

    return Binding(
      target = WorldTarget.idol(town),
      at = temples.getValue(town),
      args = landmarks.namedPlace(ARG_TEMPLE_TOWN, town),
    )
  }

  private fun rubbingFor(house: House): Binding? {
    val tomb = founderTombOf(house) ?: return null
    val rubbing = items.idOf(config.tombRubbing) ?: return null

    return tomb.copy(teaches = emptyList(), itemId = rubbing)
  }

  private fun houseOf(seed: QuestSeed): House? {
    val last = seed.subject.takeIf { seed.kind == QuestSeed.Kind.HOUSE_CLAIM && it.type == ActorType.FIGURE }?.index ?: return null
    val chronicle = chronicle()
    val record = chronicle.figures.getOrNull(last)?.dynasty?.let { chronicle.dynasties.getOrNull(it) } ?: return null

    return House(record, last)
  }

  private fun nameOf(figure: Int): FactRef {
    return FactRef(FactRef.Subject.FIGURE, figure.toLong(), FactRef.Aspect.NAME)
  }

  private fun chronicle(): Chronicle {
    return worldService.generated.world.chronicle
  }

  private companion object {
    const val HEAD_OF_HOUSEHOLD = 0

    const val ARG_HOUSE = "house"
    const val ARG_FOUNDER = "founder"
    const val ARG_LAST = "last"
    const val ARG_SEAT = "seat"
    const val ARG_TOWN = "town"
    const val ARG_NEAR = "near"
    const val ARG_GRAVEYARD = "graveyard"
    const val ARG_TEMPLE_TOWN = "temple_town"
  }
}
