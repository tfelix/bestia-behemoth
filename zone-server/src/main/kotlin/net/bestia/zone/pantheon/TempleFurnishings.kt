package net.bestia.zone.pantheon

import net.bestia.worldgen.civ.BuildingChannels
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.SettlementChannels
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.CultFate
import net.bestia.worldgen.core.CultKind
import net.bestia.worldgen.core.CultRecord
import net.bestia.worldgen.core.Domain
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.history.SiteChannels
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.prop.WorldObjectSource
import net.bestia.zone.structure.prefab.AnchorKind
import net.bestia.zone.structure.prefab.BuildingPrefabCatalogue
import net.bestia.zone.structure.prefab.BuildingPrefabLayout
import net.bestia.zone.structure.prefab.PrefabPlacement
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.DoorPoint
import net.bestia.zone.world.stream.ChunkCoords
import org.springframework.stereotype.Component
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor

/**
 * The marks a god leaves on the world, served per chunk like the trees: each temple furnished from its prefab's
 * anchors, with the idol of a second god where its town took one in, a bell and the sacred beast in stone at its door, a fallen idol in every ruined town, and an idol at each
 * sanctuary. All of it follows from the chronicle and the town buildings, but for the fallen idols masters raised.
 */
@Component
class TempleFurnishings(
  private val worldService: WorldService,
  private val prefabs: BuildingPrefabCatalogue,
  private val patrons: TownPatrons,
  private val propKinds: PropKindRegistry,
  private val raisedIdols: RaisedIdols,
  private val secondPatrons: SecondPatrons,
) : WorldObjectSource {

  override val kinds: Set<StaticEntityKind> = StaticEntityKind.entries.filter { it.isTempleFurnishing }.toSet()

  override fun sitesIn(chunk: ChunkPos): List<WorldObjectSite> {
    val config = worldService.config
    val size = config.chunkSize * config.voxelSize
    val area = Aabb(
      chunk.x * size - REACH_METRES, chunk.y * size - REACH_METRES,
      (chunk.x + 1) * size + REACH_METRES, (chunk.y + 1) * size + REACH_METRES,
    )

    val sites = ArrayList<WorldObjectSite>()
    for (feature in worldService.generated.world.features.query(area)) {
      when {
        feature.kind == FeatureKind.BUILDING && feature is FootprintFeature ->
          // A hand-built footprint in a test may lack channels; it should cost that building, as in `PrefabCells`.
          runCatching { templeOf(feature) }.getOrNull()?.let { sites += it }
        feature.kind == FeatureKind.SETTLEMENT && feature is PointMarker -> ruinOf(feature)?.let { sites += it }
        feature.kind == FeatureKind.SANCTUARY && feature is PointMarker -> sanctuaryOf(feature)?.let { sites += it }
      }
    }

    val chunkSize = config.chunkSize.toLong()
    return sites.filter {
      Math.floorDiv(it.position.x, chunkSize).toInt() == chunk.x && Math.floorDiv(it.position.y, chunkSize).toInt() == chunk.y
    }
  }

  /**
   * The furnishings of [layout] set down at [origin], its cell (0, 0, 0), turned [turns] quarter turns. The idol of
   * [second], a god the town took in besides its own, stands beside its own god's idol.
   */
  fun interiorOf(layout: BuildingPrefabLayout, origin: Vec3L, turns: Int, patron: TownPatron, second: TownPatron? = null): List<WorldObjectSite> {
    return layout.anchors.mapNotNull { anchor ->
      val kind = KIND_OF[anchor.kind] ?: StaticEntityKind.TEMPLE_IDOL.takeIf { anchor.kind == AnchorKind.SIDE_IDOL && second != null }
        ?: return@mapNotNull null
      val at = PrefabPlacement.pointOf(origin, anchor.x, anchor.y, anchor.z, turns)
      val god = if (anchor.kind == AnchorKind.SIDE_IDOL) second ?: patron else patron
      siteOf(kind, at, variantOf(kind, god), quarterTurnsYaw(anchor.facing + turns))
    }
  }

  private fun templeOf(footprint: FootprintFeature): List<WorldObjectSite> {
    val function = BuildingFunction.entries[footprint.attribute(BuildingChannels.FUNCTION).toInt()]
    if (function != BuildingFunction.TEMPLE) return emptyList()
    val town = footprint.attribute(BuildingChannels.SETTLEMENT).toInt()
    val patron = patrons.of(town) ?: return emptyList()

    val config = worldService.config
    val layout = prefabs.of(footprint.attribute(BuildingChannels.PREFAB).toInt())
    val turns = footprint.attribute(BuildingChannels.PREFAB_TURNS).toInt()
    // The voxel the floor surface is in, where `PrefabCells` stands the walls.
    val floorZ = floor(footprint.attribute(BuildingChannels.FLOOR_ELEVATION) / config.voxelSize).toLong()
    val origin = Vec3L(
      footprint.attribute(BuildingChannels.PREFAB_ORIGIN_X).toLong(),
      footprint.attribute(BuildingChannels.PREFAB_ORIGIN_Y).toLong(),
      floorZ,
    )

    return interiorOf(layout, origin, turns, patron, secondPatrons.of(town)) + doorOf(footprint, patron)
  }

  /**
   * The bell and the statue stand along the façade, on the side away from the treasury box: `Envoys` stand two
   * metres either side of the door and `ReliquaryBootRunner`'s box four metres towards -x.
   */
  private fun doorOf(footprint: FootprintFeature, patron: TownPatron): List<WorldObjectSite> {
    val bearing = Vec2d(footprint.attribute(BuildingChannels.DOOR_X), footprint.attribute(BuildingChannels.DOOR_Y))
    val door = DoorPoint.of(footprint, bearing) ?: return emptyList()
    val out = bearing.normalized()
    val along = out.perpendicular().let { if (it.x < -EPSILON || (abs(it.x) <= EPSILON && it.y < 0)) it * -1.0 else it }
    val config = worldService.config
    val z = ChunkCoords.standingZ(config, footprint.attribute(BuildingChannels.FLOOR_ELEVATION))
    val yaw = directionYaw(out)

    fun at(alongMetres: Double): Vec3L {
      val point = door + along * alongMetres + out * CLEAR_OF_WALL_METRES
      return Vec3L(Math.round(point.x / config.voxelSize), Math.round(point.y / config.voxelSize), z)
    }

    val bell = siteOf(StaticEntityKind.TEMPLE_BELL, at(BELL_ALONG_METRES), 0, yaw)
    val beast = patron.domain.sacred?.takeIf { patron.sacredSpecies != null } ?: return listOf(bell)

    return listOf(bell, siteOf(StaticEntityKind.SACRED_STATUE, at(STATUE_ALONG_METRES), beast.ordinal, yaw))
  }

  /** The idol of [shrine], a ruined town or a stamped-out cult's sanctuary, as it stands now: fallen, or raised again. */
  fun idolOf(shrine: Actor): WorldObjectSite? {
    val markers = worldService.generated.world.features.all().filterIsInstance<PointMarker>()

    return when (shrine.type) {
      ActorType.SETTLEMENT -> markers
        .firstOrNull { it.kind == FeatureKind.SETTLEMENT && it.attribute(SettlementChannels.INDEX).toInt() == shrine.index }
        ?.let(::ruinOf)
      ActorType.SITE -> markers
        .firstOrNull { it.kind == FeatureKind.SANCTUARY && cultAt(it)?.sanctuary == shrine.index }
        ?.let(::sanctuaryOf)
      else -> null
    }
  }

  private fun ruinOf(marker: PointMarker): WorldObjectSite? {
    val settlement = marker.attribute(SettlementChannels.INDEX).toInt()
    if (chronicle().settlements.getOrNull(settlement)?.isRuin != true) return null
    val patron = patrons.of(settlement) ?: return null
    val yaw = (GenRng.hashUnit(worldService.record.seed, settlement.toLong(), FALLEN_SALT) * 2 * PI).toFloat()
    val kind = if (raisedIdols.isRaised(Actor(ActorType.SETTLEMENT, settlement))) StaticEntityKind.TEMPLE_IDOL else StaticEntityKind.FALLEN_IDOL

    return siteOf(kind, standingAt(marker.position), patron.domain.ordinal, yaw)
  }

  /** The cult whose sanctuary idol stands at [at], if one does. */
  fun cultOfSanctuaryAt(at: Vec3L): Int? {
    val voxel = worldService.config.voxelSize
    val around = Aabb(at.x * voxel - REACH_METRES, at.y * voxel - REACH_METRES, at.x * voxel + REACH_METRES, at.y * voxel + REACH_METRES)

    return worldService.generated.world.features.query(around)
      .filterIsInstance<PointMarker>()
      .firstOrNull { it.kind == FeatureKind.SANCTUARY && standingAt(it.position).let { stands -> stands.x == at.x && stands.y == at.y } }
      ?.attribute(SiteChannels.CULT)?.toInt()
  }

  /**
   * A god's cult raises its god's idol, a beast cult the beast in stone, a star cult an idol of the sky. A god's idol
   * lies fallen where its cult was stamped out, until masters raise it again.
   */
  private fun sanctuaryOf(marker: PointMarker): WorldObjectSite? {
    val chronicle = chronicle()
    val cult = cultAt(marker) ?: return null
    val at = standingAt(marker.position)

    return when (cult.kind) {
      CultKind.DEITY -> chronicle.deities.getOrNull(cult.deity)?.let { siteOf(godsIdolAt(cult), at, it.domain.ordinal, 0f) }
      CultKind.BEAST -> cult.beast?.let { siteOf(StaticEntityKind.SACRED_STATUE, at, it.ordinal, 0f) }
      CultKind.STAR -> siteOf(StaticEntityKind.TEMPLE_IDOL, at, Domain.SKY.ordinal, 0f)
    }
  }

  private fun godsIdolAt(cult: CultRecord): StaticEntityKind {
    val fallen = cult.fate == CultFate.WIPED_OUT && !raisedIdols.isRaised(Actor(ActorType.SITE, cult.sanctuary))

    return if (fallen) StaticEntityKind.FALLEN_IDOL else StaticEntityKind.TEMPLE_IDOL
  }

  private fun cultAt(marker: PointMarker): CultRecord? {
    return chronicle().cults.getOrNull(marker.attribute(SiteChannels.CULT).toInt())
  }

  private fun variantOf(kind: StaticEntityKind, patron: TownPatron): Int {
    return if (kind in BY_DOMAIN) patron.domain.ordinal else 0
  }

  private fun standingAt(point: Vec2d): Vec3L {
    val config = worldService.config
    val ground = worldService.generated.base.heightAt(point.x, point.y)

    return Vec3L(
      Math.round(point.x / config.voxelSize),
      Math.round(point.y / config.voxelSize),
      ChunkCoords.standingZ(config, ground),
    )
  }

  private fun siteOf(kind: StaticEntityKind, at: Vec3L, variant: Int, yaw: Float): WorldObjectSite {
    return WorldObjectSite(
      kind = kind,
      propId = 0,
      position = at,
      variant = variant,
      heightDm = (propKinds.of(kind).collider.height * 10).toInt(),
      yaw = yaw,
    )
  }

  private fun chronicle(): Chronicle {
    return worldService.generated.world.chronicle
  }

  private companion object {
    /** Further than a temple's furthest furnishing or door prop reaches from the footprint centre. */
    const val REACH_METRES = 32.0

    const val CLEAR_OF_WALL_METRES = 1.0
    const val STATUE_ALONG_METRES = 5.0
    const val BELL_ALONG_METRES = -6.0
    const val EPSILON = 1e-6

    const val FALLEN_SALT = 0xFA11L

    val KIND_OF = mapOf(
      AnchorKind.ALTAR to StaticEntityKind.TEMPLE_ALTAR,
      AnchorKind.IDOL to StaticEntityKind.TEMPLE_IDOL,
      AnchorKind.BRAZIER to StaticEntityKind.TEMPLE_BRAZIER,
      AnchorKind.PEW to StaticEntityKind.TEMPLE_PEW,
      AnchorKind.OFFERING to StaticEntityKind.OFFERING_BOWL,
      AnchorKind.BANNER to StaticEntityKind.TEMPLE_BANNER,
    )

    val BY_DOMAIN = setOf(StaticEntityKind.TEMPLE_ALTAR, StaticEntityKind.TEMPLE_IDOL, StaticEntityKind.TEMPLE_BANNER)

    /** A building piece's turn: a quarter turn takes the model's front from +x to -y, as the client draws pieces. */
    fun quarterTurnsYaw(quarterTurns: Int): Float {
      return (Math.floorMod(quarterTurns, 4) * PI / 2).toFloat()
    }

    /** The yaw that turns the model's front towards [direction], on [quarterTurnsYaw]'s convention. */
    fun directionYaw(direction: Vec2d): Float {
      return (-atan2(direction.y, direction.x)).toFloat()
    }
  }
}
