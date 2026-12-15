package net.bestia.zone.questgen.plan

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.CultKind
import net.bestia.worldgen.core.EventKind
import net.bestia.worldgen.pop.BusinessCatalogue
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactRef
import net.bestia.zone.questgen.cult.CultSigns
import net.bestia.zone.questgen.cult.HiddenFaithful
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.townsfolk.knowledge.KnowledgeService
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Component
import kotlin.math.max

/**
 * What a hunted cult points at: who tells how it was hunted, its sanctuary's idol with the sign, the family that
 * keeps it in secret, and the guard of the hunters' town who would hear where it hides. A beast cult's sanctuary has
 * only a statue, nothing to pray at, so those are not planned.
 */
@Component
class CultBindings(
  private val worldService: WorldService,
  private val knowledge: KnowledgeService,
  private val landmarks: QuestLandmarks,
  private val faithful: HiddenFaithful,
  private val sites: SettlementSiteIndex,
) : SeedBindings {

  override val kinds = setOf(QuestSeed.Kind.CULT)

  /** @param hunters the people that turned on it */
  private class Cult(val index: Int, val hunters: Int, val sanctuary: Vec2d)

  override fun bindings(slot: BindSlot, seed: QuestSeed): List<Binding> {
    val cult = cultOf(seed) ?: return emptyList()

    val binding = when (slot) {
      BindSlot.CULT_TELLER -> tellerOf(cult)
      BindSlot.CULT_SANCTUARY -> sanctuaryOf(cult)
      BindSlot.CULT_FAITHFUL -> faithfulOf(cult)
      BindSlot.CULT_ACCUSER -> accuserOf(cult)
      else -> null
    }

    return listOfNotNull(binding)
  }

  override fun argsOf(seed: QuestSeed): Map<String, TextArg> {
    val cult = cultOf(seed) ?: return emptyMap()
    val chronicle = chronicle()

    return listOfNotNull(
      ChronicleNames.cultOf(chronicle, cult.index)?.let { ARG_CULT to TextArg.Name(it) },
      ChronicleNames.civOf(chronicle, cult.hunters)?.let { ARG_CIV to TextArg.Name(it) },
    ).toMap()
  }

  /** The town nearest the sanctuary still tells how the cult was hunted. */
  private fun tellerOf(cult: Cult): Binding? {
    val town = landmarks.nearestStandingTown(cult.sanctuary) ?: return null
    val hunted = chronicle().events.lastOrNull { it.kind == EventKind.CULT_PERSECUTED && it.actors.first() == Actor(ActorType.CULT, cult.index) }
    val household = hunted?.let { knowledge.of(town).holdersOf(it.id).firstOrNull() } ?: FIRST_HOUSE

    return Binding(
      target = WorldTarget.townsfolk(TownsfolkIdentity.of(town, household, HEAD_OF_HOUSEHOLD)),
      at = landmarks.standingTowns().getValue(town),
      args = landmarks.namedPlace(ARG_TOWN, town),
      teaches = listOfNotNull(hunted?.let { FactRef.event(it.id) }),
    )
  }

  private fun sanctuaryOf(cult: Cult): Binding {
    return Binding(
      target = WorldTarget.sanctuary(cult.index),
      at = cult.sanctuary,
      args = landmarks.namedPlace(ARG_NEAR, landmarks.nearestStandingTown(cult.sanctuary)),
      teaches = listOf(CultSigns.signOf(cult.index)),
    )
  }

  private fun faithfulOf(cult: Cult): Binding? {
    val (town, household) = faithful.of(cult.index).entries
      .mapNotNull { (town, household) -> landmarks.townAt(town)?.let { Triple(town, household, it) } }
      .minByOrNull { (_, _, at) -> landmarks.distance(at, cult.sanctuary) }
      ?.let { (town, household, _) -> town to household }
      ?: return null

    return Binding(
      target = WorldTarget.townsfolk(TownsfolkIdentity.of(town, household, HEAD_OF_HOUSEHOLD)),
      at = landmarks.townAt(town) ?: return null,
      args = landmarks.namedPlace(ARG_FAITHFUL_TOWN, town),
    )
  }

  /** The guard of the town of the hunters nearest the sanctuary; a town without barracks has its first house hear it. */
  private fun accuserOf(cult: Cult): Binding? {
    val chronicle = chronicle()
    val (town, at) = landmarks.standingTowns().entries
      .filter { (town, _) -> chronicle.settlements[town].ownerCiv == cult.hunters }
      .minByOrNull { (_, at) -> landmarks.distance(at, cult.sanctuary) }
      ?: return null

    return Binding(
      target = WorldTarget.townsfolk(TownsfolkIdentity.of(town, guardHouseOf(town), HEAD_OF_HOUSEHOLD)),
      at = at,
      args = landmarks.namedPlace(ARG_ACCUSER_TOWN, town),
    )
  }

  /** Businesses take the first households in roster order, as `Households.one` lays them out. */
  private fun guardHouseOf(town: Int): Int {
    var household = 0
    for ((type, count) in sites.siteOf(town)?.population?.businesses.orEmpty()) {
      if (BusinessCatalogue.ALL[type].id == BARRACKS) return household
      household += max(1, count)
    }

    return FIRST_HOUSE
  }

  private fun cultOf(seed: QuestSeed): Cult? {
    val index = seed.subject.takeIf { seed.kind == QuestSeed.Kind.CULT && it.type == ActorType.CULT }?.index ?: return null
    val hunters = seed.others.firstOrNull { it.type == ActorType.CIV }?.index ?: return null
    val record = chronicle().cults.getOrNull(index)?.takeIf { it.kind != CultKind.BEAST } ?: return null
    val sanctuary = landmarks.sanctuaryOf(record.index) ?: return null

    return Cult(index, hunters, sanctuary.at)
  }

  private fun chronicle(): Chronicle {
    return worldService.generated.world.chronicle
  }

  private companion object {
    const val HEAD_OF_HOUSEHOLD = 0
    const val FIRST_HOUSE = 0
    const val BARRACKS = "barracks"

    const val ARG_CULT = "cult"
    const val ARG_CIV = "civ"
    const val ARG_TOWN = "town"
    const val ARG_NEAR = "near"
    const val ARG_FAITHFUL_TOWN = "faithful_town"
    const val ARG_ACCUSER_TOWN = "accuser_town"
  }
}
