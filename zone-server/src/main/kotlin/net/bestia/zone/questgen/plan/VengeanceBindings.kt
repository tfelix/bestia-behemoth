package net.bestia.zone.questgen.plan

import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.RelationKind
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactRef
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.quest.QuestArea
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.ecs.VengeanceShades
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.townsfolk.knowledge.KnowledgeService
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import kotlin.math.floor

/** What an oath of vengeance nobody kept points at: who tells of it, and the graves of the fallen and their slayer. */
@Component
class VengeanceBindings(
  private val worldService: WorldService,
  private val knowledge: KnowledgeService,
  private val landmarks: QuestLandmarks,
  private val items: ItemTemplateRegistry,
  private val config: QuestgenConfig,
  private val bestias: BestiaCatalogue,
) : SeedBindings {

  override val kinds = setOf(QuestSeed.Kind.VENGEANCE)

  /** @param sworn the event the oath was sworn in */
  private class Oath(val avenger: Int, val slain: Int, val slayer: Int?, val sworn: Int)

  override fun bindings(slot: BindSlot, seed: QuestSeed): List<Binding> {
    val oath = oathOf(seed) ?: return emptyList()

    val binding = when (slot) {
      BindSlot.OATH_TELLER -> tellerOf(oath)
      BindSlot.SLAIN_GRAVE -> slainGraveOf(oath)
      BindSlot.SLAYER_SHADE -> shadeOf(oath)
      BindSlot.SLAIN_OFFERING -> offeringAt(oath.slain, ARG_GRAVEYARD)
      BindSlot.SLAYER_OFFERING -> oath.slayer?.let { offeringAt(it, ARG_SLAYER_GRAVEYARD) }
      else -> null
    }

    return listOfNotNull(binding)
  }

  override fun argsOf(seed: QuestSeed): Map<String, TextArg> {
    val oath = oathOf(seed) ?: return emptyMap()
    val chronicle = chronicle()

    return listOfNotNull(
      ChronicleNames.figureOf(chronicle, oath.avenger)?.let { ARG_AVENGER to TextArg.Name(it) },
      ChronicleNames.figureOf(chronicle, oath.slain)?.let { ARG_SLAIN to TextArg.Name(it) },
      oath.slayer?.let { ChronicleNames.figureOf(chronicle, it) }?.let { ARG_SLAYER to TextArg.Name(it) },
    ).toMap()
  }

  /** A house of the town the avenger came from still tells of the oath. Where the town is gone, the nearest that stands. */
  private fun tellerOf(oath: Oath): Binding? {
    val home = chronicle().figures[oath.avenger].homeSettlement
    val homeAt = landmarks.townAt(home) ?: return null
    val town = home.takeIf { it in landmarks.standingTowns() } ?: landmarks.nearestStandingTown(homeAt) ?: return null
    val at = landmarks.townAt(town) ?: return null
    val household = knowledge.of(town).holdersOf(oath.sworn).firstOrNull() ?: FIRST_HOUSE

    return Binding(
      target = WorldTarget.townsfolk(TownsfolkIdentity.of(town, household, HEAD_OF_HOUSEHOLD)),
      at = at,
      args = landmarks.namedPlace(ARG_TOWN, town),
      teaches = listOf(FactRef.event(oath.sworn)),
    )
  }

  /** The fallen's grave tells how and by whose hand they fell. */
  private fun slainGraveOf(oath: Oath): Binding? {
    val grave = landmarks.graveOf(oath.slain) ?: return null

    return Binding(
      target = WorldTarget.grave(oath.slain),
      at = grave.at,
      args = landmarks.namedPlace(ARG_GRAVEYARD, grave.settlement),
      teaches = listOfNotNull(nameOf(oath.slain), FactRef(FactRef.Subject.FIGURE, oath.slain.toLong(), FactRef.Aspect.FATE), oath.slayer?.let(::nameOf)),
    )
  }

  /** Where the fallen fell. Null when the history kept no record of the death. */
  private fun fieldOf(slain: Int): Vec2d? {
    val chronicle = chronicle()
    val death = chronicle.relations.firstOrNull { it.kind == RelationKind.SLAYER && it.to == slain }?.since ?: return null

    return chronicle.events.firstOrNull { it.id == death }?.where
  }

  /** The slayer's shade walks the field the fallen died on. Nobody slew a figure the history names no slayer for. */
  private fun shadeOf(oath: Oath): Binding? {
    oath.slayer ?: return null
    val field = fieldOf(oath.slain) ?: return null

    val voxelSize = worldService.config.voxelSize
    val onTheField = QuestArea.Around(
      x = floor(field.x / voxelSize).toLong(),
      y = floor(field.y / voxelSize).toLong(),
      radius = (config.shadeFieldRadiusMetres / voxelSize).toLong(),
    )

    return Binding(
      target = WorldTarget.shade(oath.slain),
      at = field,
      args = landmarks.namedPlace(ARG_NEAR, landmarks.nearestStandingTown(field)),
      speciesId = bestias.byIdentifier(VengeanceShades.SPECIES).id,
      area = onTheField,
    )
  }

  private fun offeringAt(figure: Int, graveyardArg: String): Binding? {
    val grave = landmarks.graveOf(figure) ?: return null
    val offering = items.idOf(config.graveOffering) ?: return null

    return Binding(
      target = WorldTarget.grave(figure),
      at = grave.at,
      args = landmarks.namedPlace(graveyardArg, grave.settlement),
      itemId = offering,
    )
  }

  private fun oathOf(seed: QuestSeed): Oath? {
    val avenger = seed.subject.takeIf { seed.kind == QuestSeed.Kind.VENGEANCE && it.type == ActorType.FIGURE }?.index ?: return null
    val slain = seed.others.firstOrNull { it.type == ActorType.FIGURE }?.index ?: return null
    val relations = chronicle().relations
    val sworn = relations.firstOrNull { it.kind == RelationKind.AVENGER && it.from == avenger && it.to == slain }?.since ?: return null
    val slayer = relations.firstOrNull { it.kind == RelationKind.SLAYER && it.to == slain }?.from

    return Oath(avenger, slain, slayer, sworn)
  }

  private fun nameOf(figure: Int): FactRef {
    return FactRef(FactRef.Subject.FIGURE, figure.toLong(), FactRef.Aspect.NAME)
  }

  private fun chronicle(): Chronicle {
    return worldService.generated.world.chronicle
  }

  private companion object {
    /** A tale is told by whoever answers the door. */
    const val HEAD_OF_HOUSEHOLD = 0

    /** Whoever lives in the first house speaks for a town where no one house remembers the oath. */
    const val FIRST_HOUSE = 0

    const val ARG_TOWN = "town"
    const val ARG_NEAR = "near"
    const val ARG_GRAVEYARD = "graveyard"
    const val ARG_SLAYER_GRAVEYARD = "slayer_graveyard"
    const val ARG_AVENGER = "avenger"
    const val ARG_SLAIN = "slain"
    const val ARG_SLAYER = "slayer"
  }
}
