package net.bestia.zone.questgen.plan

import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.dress.FixtureChannels
import net.bestia.worldgen.dress.FixtureKind
import net.bestia.worldgen.render.optionalAttribute
import net.bestia.worldgen.treasure.TreasureChannels
import net.bestia.worldgen.civ.BuildingChannels
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.history.SiteChannels
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.world.SettlementLoreService
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import kotlin.math.hypot

/**
 * The markers of the generated world a quest step can point at, by what they hold: caches, named graves, towns.
 * One walk over the features of the world, kept until the world is made anew. Off the tick.
 */
@Component
class QuestLandmarks(private val worldService: WorldService) {

  /** @param facing the way a headstone faces, in radians from east, anticlockwise */
  class Spot(val id: Long, val at: Vec2d, val settlement: Int = -1, val facing: Double = 0.0)

  private class Markers(
    val cacheByArtifact: Map<Int, Spot>,
    val graveByFigure: Map<Int, Spot>,
    val sanctuaryByCult: Map<Int, Spot>,
    val townPositions: Map<Int, Vec2d>,
    val templeTowns: Set<Int>,
  )

  @Volatile
  private var markers: Markers? = null

  fun cacheOf(artifact: Int): Spot? {
    return markers().cacheByArtifact[artifact]
  }

  /** The artifact that lies in the cache, or null for a cache without one. */
  fun artifactIn(cacheId: Long): Int? {
    return markers().cacheByArtifact.entries.firstOrNull { it.value.id == cacheId }?.key
  }

  /** The named grave of a figure, in the cemetery of [Spot.settlement]. */
  fun graveOf(figure: Int): Spot? {
    return markers().graveByFigure[figure]
  }

  /** The sanctuary of a cult of the chronicle. */
  fun sanctuaryOf(cult: Int): Spot? {
    return markers().sanctuaryByCult[cult]
  }

  /** Where a town lies, standing or in ruins. */
  fun townAt(settlement: Int): Vec2d? {
    return markers().townPositions[settlement]
  }

  fun townPositions(): Map<Int, Vec2d> {
    return markers().townPositions
  }

  fun standingTowns(): Map<Int, Vec2d> {
    val chronicle = chronicle()

    return markers().townPositions.filterKeys { chronicle.settlementStood(it, chronicle.presentYear) }
  }

  /** The towns with a temple, where a master can pray at the idol of the town's god. */
  fun templeTowns(): Set<Int> {
    return markers().templeTowns
  }

  fun nearestStandingTown(at: Vec2d): Int? {
    return standingTowns().minByOrNull { (_, town) -> distance(town, at) }?.key
  }

  /** The name of [settlement] under [arg]. A text always gets its place, so no line shows a bare placeholder. */
  fun namedPlace(arg: String, settlement: Int?): Map<String, TextArg> {
    val name = settlement?.let { ChronicleNames.placeOf(chronicle(), it) }

    return mapOf(arg to if (name == null) TextArg.Token(UNKNOWN_PLACE) else TextArg.Name(name))
  }

  fun distance(a: Vec2d, b: Vec2d): Double {
    return hypot(a.x - b.x, a.y - b.y)
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    markers = null
  }

  private fun markers(): Markers {
    markers?.let { return it }

    val generated = worldService.generated
    val points = generated.world.features.all().filterIsInstance<PointMarker>()
    val caches = points
      .filter { it.kind == FeatureKind.TREASURE_CACHE && it.attribute(TreasureChannels.ARTIFACT) >= 0 }
      .associate { it.attribute(TreasureChannels.ARTIFACT).toInt() to Spot(it.id.value, it.position) }
    val graves = points
      .filter { it.kind == FeatureKind.FIXTURE && it.optionalAttribute(FixtureChannels.KIND)?.toInt() == FixtureKind.NAMED_GRAVE.ordinal }
      .associate {
        it.attribute(FixtureChannels.FIGURE).toInt() to
          Spot(
            it.id.value,
            it.position,
            it.optionalAttribute(FixtureChannels.SETTLEMENT)?.toInt() ?: -1,
            it.optionalAttribute(FixtureChannels.YAW) ?: 0.0,
          )
      }

    val sanctuaries = points
      .filter { it.kind == FeatureKind.SANCTUARY }
      .associate { it.attribute(SiteChannels.CULT).toInt() to Spot(it.id.value, it.position) }

    val temples = generated.world.features.all()
      .filter { it.kind == FeatureKind.BUILDING }
      .filterIsInstance<FootprintFeature>()
      .mapNotNull { building ->
        // A hand-built footprint in a test may lack channels, as in `TempleFurnishings`.
        runCatching {
          building.attribute(BuildingChannels.SETTLEMENT).toInt()
            .takeIf { BuildingFunction.entries[building.attribute(BuildingChannels.FUNCTION).toInt()] == BuildingFunction.TEMPLE }
        }.getOrNull()
      }
      .toSet()

    return Markers(caches, graves, sanctuaries, SettlementLoreService.settlementPositions(generated), temples).also { markers = it }
  }

  private fun chronicle(): Chronicle {
    return worldService.generated.world.chronicle
  }

  private companion object {
    const val UNKNOWN_PLACE = "QUESTGEN_UNKNOWN_PLACE"
  }
}
