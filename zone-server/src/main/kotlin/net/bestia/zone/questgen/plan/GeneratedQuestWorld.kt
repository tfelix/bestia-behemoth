package net.bestia.zone.questgen.plan

import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.dress.FixtureChannels
import net.bestia.worldgen.dress.FixtureKind
import net.bestia.worldgen.render.optionalAttribute
import net.bestia.worldgen.treasure.TreasureChannels
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactRef
import net.bestia.zone.heirloom.Heirloom
import net.bestia.zone.heirloom.HeirloomItems
import net.bestia.zone.heirloom.Heirlooms
import net.bestia.zone.questgen.seed.CrackingSealWatch
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.worldboss.FreedWorldBosses
import net.bestia.zone.worldboss.BossBanes
import net.bestia.zone.worldboss.SealRites
import net.bestia.zone.worldboss.WorldBossLairService
import net.bestia.zone.worldboss.WorldBossMonsters
import net.bestia.zone.spawn.ecs.ambient.AmbientSiteResolver
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.townsfolk.knowledge.KnowledgeService
import net.bestia.zone.townsfolk.knowledge.LegendKnowledge
import net.bestia.zone.townsfolk.persistence.Rumour
import net.bestia.zone.townsfolk.rumour.RumourRegistry
import net.bestia.zone.treasure.Relics
import net.bestia.zone.world.SettlementLoreService
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import kotlin.math.hypot

/**
 * Finds the real things of the generated world a quest step can point at. Everything is read from the world
 * tier, so a thing is found whether or not its entity is spawned. Off the tick.
 */
@Component
class GeneratedQuestWorld(
  private val worldService: WorldService,
  private val knowledge: KnowledgeService,
  private val relics: Relics,
  private val sites: AmbientSiteResolver,
  private val rumours: RumourRegistry,
  private val world: WorldView,
  private val heirlooms: Heirlooms,
  private val heirloomItems: HeirloomItems,
  private val crackingSeals: CrackingSealWatch,
  private val bossMonsters: WorldBossMonsters,
  private val lairs: WorldBossLairService,
  private val freedBosses: FreedWorldBosses,
) : QuestWorld {

  private class Spot(val id: Long, val at: Vec2d, val settlement: Int = -1)

  /** The markers a quest can point at, by what they hold. One walk over the features of the world. */
  private class Landmarks(
    val cacheByArtifact: Map<Int, Spot>,
    val graveByFigure: Map<Int, Spot>,
    val townPositions: Map<Int, Vec2d>,
  )

  @Volatile
  private var landmarks: Landmarks? = null

  override fun bindings(slot: BindSlot, seed: QuestSeed): List<Binding> {
    when (slot) {
      BindSlot.TOWN_NEED -> return listOfNotNull(townNeedOf(seed))
      BindSlot.NEWS_TELLER -> return listOfNotNull(newsTellerOf(seed))
      BindSlot.NEWS_LISTENER -> return listOfNotNull(newsListenerOf(seed))
      BindSlot.FAMILY_HEAD -> return listOfNotNull(familyHeadOf(seed))
      BindSlot.FALLEN_REMAINS -> return listOfNotNull(remainsOf(seed))
      BindSlot.IDOL_STONE -> return listOfNotNull(idolMaterialOf(seed, STONE))
      BindSlot.IDOL_GOODS -> return listOfNotNull(idolMaterialOf(seed, GOODS))
      else -> {}
    }
    if (seed.subject.type == ActorType.MONSTER) {
      val monster = seed.subject.index
      // A seal quest teaches how the boss was bound, a slay quest what it is weak against.
      val lesson = if (seed.kind == QuestSeed.Kind.SLAY_BOSS) BossBanes.baneOf(monster) else SealRites.riteOf(monster)
      return when (slot) {
        BindSlot.SEAL_TELLER, BindSlot.BOSS_TELLER -> bossTellersOf(monster, lesson)
        BindSlot.HERO_GRAVE -> listOfNotNull(heroGraveOf(monster, lesson))
        BindSlot.CRACKING_SEAL -> listOfNotNull(crackingSealOf(monster))
        BindSlot.WORLD_BOSS -> listOfNotNull(worldBossOf(monster))
        else -> emptyList()
      }
    }
    if (seed.subject.type != ActorType.ARTIFACT) {
      return emptyList()
    }
    val artifact = seed.subject.index

    return when (slot) {
      BindSlot.RELIC_CACHE -> listOfNotNull(cacheOf(artifact))
      BindSlot.LEGEND_TELLER -> tellersOf(artifact)
      BindSlot.LOSS_WITNESS -> lossWitnessesOf(artifact)
      BindSlot.KEEPER_GRAVE -> listOfNotNull(keeperGraveOf(artifact))
      BindSlot.HOME_TEMPLE -> listOfNotNull(homeTempleOf(artifact))
      else -> emptyList()
    }
  }

  override fun argsOf(seed: QuestSeed): Map<String, TextArg> {
    heirloomOf(seed)?.let { return heirloomArgsOf(it) }
    if (seed.subject.type == ActorType.MONSTER) {
      val name = ChronicleNames.monsterOf(chronicle(), seed.subject.index) ?: return emptyMap()
      return mapOf(ARG_MONSTER to TextArg.Name(name))
    }
    if (seed.subject.type != ActorType.ARTIFACT) {
      return emptyMap()
    }
    val name = ChronicleNames.artifactOf(chronicle(), seed.subject.index) ?: return emptyMap()

    return mapOf(ARG_ARTIFACT to TextArg.Name(name))
  }

  override fun levelAt(at: Vec2d): Int {
    return sites.levelsAt(at.x, at.y).last
  }

  /** A house in the town that heard the news and still tells it. The town's first house when all of it knows. */
  private fun newsTellerOf(seed: QuestSeed): Binding? {
    val from = seed.others.firstOrNull { it.type == ActorType.SETTLEMENT }?.index ?: return null
    val at = standingTowns()[from] ?: return null
    // What a town has heard is kept on the tick.
    val rumourId = seed.news?.rumourId ?: return null
    val stillTold = world.read { rumours.heardBy(from).any { it.id == rumourId } }
    if (!stillTold) {
      return null
    }
    val topic = Rumour.TOPIC_BASE + rumourId.toInt()
    val household = knowledge.of(from).holdersOf(topic).firstOrNull() ?: FIRST_HOUSE

    return Binding(WorldTarget.townsfolk(TownsfolkIdentity.of(from, household, HEAD_OF_HOUSEHOLD)), at, namedPlace(ARG_FROM, from))
  }

  /** Anybody of the town may be told: the word goes round from there. */
  private fun newsListenerOf(seed: QuestSeed): Binding? {
    val to = seed.subject.takeIf { it.type == ActorType.SETTLEMENT }?.index ?: return null
    val at = standingTowns()[to] ?: return null

    return Binding(WorldTarget.settlement(to), at, namedPlace(ARG_TO, to))
  }

  /** The fallen idol of the seed's ruin, where everything raising it takes is laid down. */
  private fun idolMaterialOf(seed: QuestSeed, index: Int): Binding? {
    val material = seed.materials.getOrNull(index) ?: return null
    val ruin = seed.subject.takeIf { seed.kind == QuestSeed.Kind.IDOL_RESTORE }?.index ?: return null
    val at = landmarks().townPositions[ruin] ?: return null

    return Binding(
      target = WorldTarget.settlement(ruin),
      at = at,
      args = namedPlace(ARG_RUIN, ruin) + namedPlace(ARG_TOWN, seed.askingTown),
      itemId = material.itemId,
      amount = material.amount,
    )
  }

  /** The town of a seed about goods, and what it lacks. */
  private fun townNeedOf(seed: QuestSeed): Binding? {
    val need = seed.need ?: return null
    val town = seed.subject.takeIf { it.type == ActorType.SETTLEMENT }?.index ?: return null
    val at = standingTowns()[town] ?: return null

    return Binding(
      target = WorldTarget.settlement(town),
      at = at,
      args = namedPlace(ARG_TOWN, town) + mapOf(ARG_ITEM to TextArg.Item(need.itemId), ARG_AMOUNT to TextArg.Number(need.amount.toLong())),
      itemId = need.itemId,
      amount = need.amount,
    )
  }

  /**
   * Households that tell the true legend of the boss, in the towns nearest where the history left it. When no grave
   * names whoever bound or slew it, the tale itself teaches [lesson].
   */
  private fun bossTellersOf(monster: Int, lesson: FactRef): List<Binding> {
    val chronicle = chronicle()
    val sealAt = chronicle.sites.getOrNull(chronicle.monsters[monster].site)?.position ?: return emptyList()
    val positions = landmarks().townPositions
    val teaches = if (heroGraveOf(monster, lesson) == null) listOf(lesson) else emptyList()

    return standingTowns().entries
      .filter { (_, at) -> distance(at, sealAt) <= SettlementLoreService.NEARBY_RANGE * 2 }
      .sortedWith(compareBy({ distance(it.value, sealAt) }, { it.key }))
      .mapNotNull { (town, at) ->
        val legend = LegendKnowledge.toldAt(chronicle, town, worldService.record.seed, positions)
          .firstOrNull { it.subject.monster == monster && it.truth == LegendKnowledge.Truth.TRUE } ?: return@mapNotNull null
        val household = knowledge.of(town).holdersOf(legend.knowledge.topic).firstOrNull() ?: return@mapNotNull null

        Binding(WorldTarget.townsfolk(TownsfolkIdentity.of(town, household, HEAD_OF_HOUSEHOLD)), at, namedPlace(ARG_TOWN, town), teaches)
      }
      .take(MAX_TELLERS)
  }

  /** The grave of whoever sealed or slew the boss, which names them and so teaches [lesson]. */
  private fun heroGraveOf(monster: Int, lesson: FactRef): Binding? {
    val chronicle = chronicle()
    val hero = chronicle.monsters[monster].hero.takeIf { it >= 0 } ?: return null
    val grave = landmarks().graveByFigure[hero] ?: return null
    val name = ChronicleNames.figureOf(chronicle, hero) ?: return null

    return Binding(
      target = WorldTarget.grave(hero),
      at = grave.at,
      args = mapOf(ARG_HERO to TextArg.Name(name)) + namedPlace(ARG_GRAVEYARD, grave.settlement),
      teaches = listOf(FactRef(FactRef.Subject.FIGURE, hero.toLong(), FactRef.Aspect.NAME), lesson),
    )
  }

  /** The boss where it stands: in its lair, or, freed from its seal, wherever it walks now. */
  private fun worldBossOf(monster: Int): Binding? {
    val species = bossMonsters.all().entries.firstOrNull { it.value == monster }?.key ?: return null
    val (target, at) = world.read {
      lairs.lairs.firstOrNull { it.monster == monster && !lairs.isSlain(it.identity.featureId) }
        ?.let { WorldTarget.lair(it.identity.featureId) to it.position }
        ?: freedBosses.standing(this).firstOrNull { it.speciesId == species }?.let { WorldTarget.lair(it.boardId) to it.at }
    } ?: return null
    val spot = Vec2d(at.x.toDouble(), at.y.toDouble())
    val near = standingTowns().minByOrNull { (_, town) -> distance(town, spot) }?.key

    return Binding(target, spot, namedPlace(ARG_NEAR, near), speciesId = species)
  }

  /** The seal, while it cracks: the place to help bind it again. */
  private fun crackingSealOf(monster: Int): Binding? {
    val at = crackingSeals.crackingNow()[monster] ?: return null
    val spot = Vec2d(at.x.toDouble(), at.y.toDouble())
    val near = standingTowns().minByOrNull { (_, town) -> distance(town, spot) }?.key

    return Binding(WorldTarget.seal(monster), spot, namedPlace(ARG_NEAR, near))
  }

  /** The head of the family that lost the soldier, who asks for what he carried and takes it back. */
  private fun familyHeadOf(seed: QuestSeed): Binding? {
    val heirloom = heirloomOf(seed) ?: return null
    val at = standingTowns()[heirloom.settlement] ?: return null

    return Binding(
      target = WorldTarget.townsfolk(heirloom.head),
      at = at,
      args = namedPlace(ARG_TOWN, heirloom.settlement),
      teaches = listOfNotNull(heirloom.cause?.let { FactRef.event(it) }),
      itemId = heirloomItems.itemIdOf(heirloom),
    )
  }

  /** Where the soldier fell, named by the standing town nearest to it. */
  private fun remainsOf(seed: QuestSeed): Binding? {
    val heirloom = heirloomOf(seed) ?: return null
    val near = standingTowns().minByOrNull { (_, at) -> distance(at, heirloom.at) }?.key

    return Binding(heirloom.remains, heirloom.at, namedPlace(ARG_NEAR, near))
  }

  private fun heirloomArgsOf(heirloom: Heirloom): Map<String, TextArg> {
    val house = heirloom.house?.let { ChronicleNames.houseOf(chronicle(), it) }

    return listOfNotNull(
      ARG_ANCESTOR to TextArg.Name(heirloomItems.ancestorOf(heirloom)),
      heirloomItems.itemIdOf(heirloom)?.let { ARG_ITEM to TextArg.Item(it) },
      house?.let { ARG_HOUSE to TextArg.Name(it) },
    ).toMap()
  }

  private fun heirloomOf(seed: QuestSeed): Heirloom? {
    val fallen = seed.fallen ?: return null
    // The families are worked out from the settlement sites, which are built on the tick.
    return world.read { heirlooms.at(WorldTarget.remains(fallen.site, fallen.order)) }
  }

  /** The artifact that lies in the cache, or null for a cache without one. */
  fun artifactIn(cacheId: Long): Int? {
    return landmarks().cacheByArtifact.entries.firstOrNull { it.value.id == cacheId }?.key
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    landmarks = null
  }

  private fun cacheOf(artifact: Int): Binding? {
    val cache = landmarks().cacheByArtifact[artifact] ?: return null
    val near = standingTowns().minByOrNull { (_, at) -> distance(at, cache.at) }?.key

    return Binding(
      target = WorldTarget.cache(cache.id),
      at = cache.at,
      args = namedPlace(ARG_NEAR, near),
      teaches = listOf(FactRef(FactRef.Subject.ARTIFACT, artifact.toLong(), FactRef.Aspect.PLACE)),
    )
  }

  /** Households that tell the legend of the artifact as it was, in the towns nearest its resting place. */
  private fun tellersOf(artifact: Int): List<Binding> {
    val chronicle = chronicle()
    val restingAt = chronicle.sites.getOrNull(chronicle.artifacts[artifact].restingSite)?.position ?: return emptyList()
    val positions = landmarks().townPositions

    return standingTowns().entries
      .filter { (_, at) -> distance(at, restingAt) <= SettlementLoreService.NEARBY_RANGE }
      .sortedWith(compareBy({ distance(it.value, restingAt) }, { it.key }))
      .mapNotNull { (town, at) ->
        val legend = LegendKnowledge.toldAt(chronicle, town, worldService.record.seed, positions)
          .firstOrNull { it.subject.artifact == artifact && it.truth == LegendKnowledge.Truth.TRUE }
          ?: return@mapNotNull null
        val household = knowledge.of(town).holdersOf(legend.knowledge.topic).firstOrNull() ?: return@mapNotNull null

        Binding(
          target = WorldTarget.townsfolk(TownsfolkIdentity.of(town, household, HEAD_OF_HOUSEHOLD)),
          at = at,
          args = namedPlace(ARG_TOWN, town),
          teaches = listOf(FactRef(FactRef.Subject.ARTIFACT, artifact.toLong(), FactRef.Aspect.NAME)),
        )
      }
      .take(MAX_TELLERS)
  }

  /** Households that remember the event the artifact was lost in, in the towns nearest its resting place. */
  private fun lossWitnessesOf(artifact: Int): List<Binding> {
    val chronicle = chronicle()
    val record = chronicle.artifacts[artifact]
    val lostIn = record.provenance.lastOrNull() ?: return emptyList()
    val restingAt = chronicle.sites.getOrNull(record.restingSite)?.position ?: return emptyList()

    return standingTowns().entries
      .sortedWith(compareBy({ distance(it.value, restingAt) }, { it.key }))
      .take(TOWNS_ASKED)
      .mapNotNull { (town, at) ->
        val household = knowledge.of(town).holdersOf(lostIn).firstOrNull() ?: return@mapNotNull null

        Binding(
          target = WorldTarget.townsfolk(TownsfolkIdentity.of(town, household, HEAD_OF_HOUSEHOLD)),
          at = at,
          args = namedPlace(ARG_TOWN, town),
          teaches = listOf(FactRef.event(lostIn), FactRef(FactRef.Subject.ARTIFACT, artifact.toLong(), FactRef.Aspect.NAME)),
        )
      }
      .take(MAX_TELLERS)
  }

  /** The grave of the last figure in the artifact's story who has one. */
  private fun keeperGraveOf(artifact: Int): Binding? {
    val chronicle = chronicle()
    val graves = landmarks().graveByFigure
    val keeper = chronicle.provenanceOf(artifact).asReversed()
      .flatMap { event -> event.actors.filter { it.type == ActorType.FIGURE } }
      .firstOrNull { it.index in graves }
      ?: return null
    val grave = graves.getValue(keeper.index)
    val name = ChronicleNames.figureOf(chronicle, keeper.index) ?: return null

    return Binding(
      target = WorldTarget.grave(keeper.index),
      at = grave.at,
      args = mapOf(ARG_KEEPER to TextArg.Name(name)) + namedPlace(ARG_GRAVEYARD, grave.settlement),
      teaches = listOf(
        FactRef(FactRef.Subject.FIGURE, keeper.index.toLong(), FactRef.Aspect.NAME),
        FactRef(FactRef.Subject.FIGURE, keeper.index.toLong(), FactRef.Aspect.FATE),
      ),
    )
  }

  private fun homeTempleOf(artifact: Int): Binding? {
    val home = chronicle().artifacts[artifact].homeTemple
    val at = standingTowns()[home] ?: return null
    val relicItem = relics.itemIdOf(artifact) ?: return null

    return Binding(WorldTarget.settlement(home), at, namedPlace(ARG_HOME, home), itemId = relicItem)
  }

  private fun namedPlace(arg: String, settlement: Int?): Map<String, TextArg> {
    val name = settlement?.let { ChronicleNames.placeOf(chronicle(), it) }

    // A text always gets its place, so no line shows a bare placeholder.
    return mapOf(arg to if (name == null) TextArg.Token(UNKNOWN_PLACE) else TextArg.Name(name))
  }

  private fun standingTowns(): Map<Int, Vec2d> {
    val chronicle = chronicle()

    return landmarks().townPositions.filterKeys { chronicle.settlementStood(it, chronicle.presentYear) }
  }

  private fun landmarks(): Landmarks {
    landmarks?.let { return it }

    val generated = worldService.generated
    val markers = generated.world.features.all().filterIsInstance<PointMarker>()
    val caches = markers
      .filter { it.kind == FeatureKind.TREASURE_CACHE && it.attribute(TreasureChannels.ARTIFACT) >= 0 }
      .associate { it.attribute(TreasureChannels.ARTIFACT).toInt() to Spot(it.id.value, it.position) }
    val graves = markers
      .filter { it.kind == FeatureKind.FIXTURE && it.optionalAttribute(FixtureChannels.KIND)?.toInt() == FixtureKind.NAMED_GRAVE.ordinal }
      .associate {
        it.attribute(FixtureChannels.FIGURE).toInt() to
          Spot(it.id.value, it.position, it.optionalAttribute(FixtureChannels.SETTLEMENT)?.toInt() ?: -1)
      }

    return Landmarks(caches, graves, SettlementLoreService.settlementPositions(generated)).also { landmarks = it }
  }

  private fun distance(a: Vec2d, b: Vec2d): Double {
    return hypot(a.x - b.x, a.y - b.y)
  }

  private fun chronicle(): Chronicle {
    return worldService.generated.world.chronicle
  }

  private companion object {
    /** A legend is offered by whoever answers the door. */
    const val HEAD_OF_HOUSEHOLD = 0

    /** More tellers than this only repeat the same towns in the planner's choice. */
    const val MAX_TELLERS = 3

    /** How many of the nearest towns are asked who remembers a loss. A far town would make the walk too long. */
    const val TOWNS_ASKED = 8

    const val UNKNOWN_PLACE = "QUESTGEN_UNKNOWN_PLACE"

    const val ARG_ARTIFACT = "artifact"
    const val ARG_TOWN = "town"
    const val ARG_NEAR = "near"
    const val ARG_KEEPER = "keeper"
    const val ARG_GRAVEYARD = "graveyard"
    const val ARG_HOME = "home"
    const val ARG_ITEM = "item"
    const val ARG_AMOUNT = "amount"
    const val ARG_FROM = "from"
    const val ARG_TO = "to"
    const val ARG_ANCESTOR = "ancestor"
    const val ARG_MONSTER = "monster"
    const val ARG_HERO = "hero"
    const val ARG_HOUSE = "house"
    const val ARG_RUIN = "ruin"

    /** Where a fallen idol's materials stand in its seed. */
    const val STONE = 0
    const val GOODS = 1

    /** Whoever lives in the first house speaks for a town that has no one house to ask. */
    const val FIRST_HOUSE = 0
  }
}
