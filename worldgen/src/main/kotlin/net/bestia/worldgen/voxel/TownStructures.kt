package net.bestia.worldgen.voxel

import net.bestia.worldgen.atonement.AtonementShrineChannels
import net.bestia.worldgen.civ.BuildingChannels
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.RoofShape
import net.bestia.worldgen.civ.WallChannels
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.core.Faction
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.core.SiteKind
import net.bestia.worldgen.dress.FixtureKind
import net.bestia.worldgen.history.SiteChannels
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.vector.MarkerFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.Profiles
import net.bestia.worldgen.vector.Quantize
import net.bestia.worldgen.vector.Vec2d
import net.bestia.worldgen.vector.VectorFeature
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Vertical spans of worked ground over one voxel column: material [add]ed, and material [remove]d.
 *
 * A reusable buffer rather than a list of objects, because this is filled once per column of every chunk
 * that contains a town - a city fills it a quarter of a million times per chunk pass - and allocating a
 * list per column would dominate the cost of materialising a town.
 *
 * ### Removal is spelled AIR, not an inverted span
 *
 * A removal is a span whose material is [BlockType.AIR], which is exactly how a player breaking a block is
 * spelled one tier up - `ChunkDelta.set(x, y, z, AIR)`. Generation and digging therefore share one
 * vocabulary rather than each having its own, and every reader that already switches on a material id keeps
 * working.
 *
 * The alternative - reading `to <= from` as "remove between them" - was rejected, and the rejection is the
 * reason that check **stays a silent drop**: an `add` whose two elevations arrive the wrong way round is a
 * routine slip, and under an inverted-span convention it would quietly delete the ground instead of quietly
 * building nothing. A hole in a hillside is a much worse failure than a missing plinth, and neither is worth
 * the risk of confusing the two.
 *
 * ### Eight spans, and a count of what did not fit
 *
 * Four was enough for the worst *additive* column - a plinth, a wall below a window, a wall above it, and a
 * roof. Two producers now fill one buffer, so a column can want a building's four spans and a passage carved
 * under it, and eight is the worst realistic total. A ninth is still dropped rather than growing the buffer,
 * but it is now counted: silent truncation in a shared buffer reads as one column keeping its rock, which
 * would look like a plug in a passage and nothing like a capacity limit. [dropped] is what makes it
 * diagnosable instead of mysterious.
 */
class StructureSpans {

  private val bottom = DoubleArray(CAPACITY)
  private val top = DoubleArray(CAPACITY)
  private val block = IntArray(CAPACITY)

  var count: Int = 0
    private set

  /**
   * Spans discarded because the buffer was full, for the life of this buffer.
   *
   * Deliberately **not** reset by [clear], which runs per column: a per-column counter can only ever read 0
   * or a small number and would have to be checked a quarter of a million times to be worth anything. One
   * buffer serves one chunk, so this is "how many spans this chunk lost", which is a number a caller can
   * print once and act on.
   */
  var dropped: Int = 0
    private set

  fun clear() {
    count = 0
  }

  /** Worked material standing over the ground: masonry, planking, spoil. Never air - see [remove]. */
  fun add(fromElevation: Double, toElevation: Double, material: BlockType) {
    require(material != BlockType.AIR) {
      "Air is how a removal is spelled, so adding it is ambiguous; call remove($fromElevation, $toElevation)"
    }
    push(fromElevation, toElevation, material.id)
  }

  /**
   * Ground taken away: a shaft, a passage, a doorway.
   *
   * The span is the *void* - `from` is the floor it leaves and `to` the ceiling - so a hole that is to reach
   * the open air must have a `to` above the surface. See `ChunkMaterializer.carve`, which decides how the two
   * bounding voxels come out.
   */
  fun remove(fromElevation: Double, toElevation: Double) {
    push(fromElevation, toElevation, BlockType.AIR.id)
  }

  private fun push(fromElevation: Double, toElevation: Double, material: Int) {
    // Before the capacity check, so a degenerate span is not counted as a truncation. They are different
    // failures: one is a caller asking for nothing, the other is this buffer refusing something.
    if (toElevation <= fromElevation) return
    if (count >= CAPACITY) {
      dropped++
      return
    }

    bottom[count] = fromElevation
    top[count] = toElevation
    block[count] = material
    count++
  }

  fun bottomOf(i: Int) = bottom[i]
  fun topOf(i: Int) = top[i]
  fun blockOf(i: Int) = block[i]

  /** Whether span `i` takes material away rather than putting it there. */
  fun isRemoval(i: Int) = block[i] == AIR_ID

  /**
   * The highest point any *added* span reaches, or [Double.NaN] when there are none.
   *
   * Removals are skipped, because every caller asks this to find out whether something has been built over
   * this column - is there a roof above it, a deck, a wall - and a hole is the opposite of an answer to that.
   * Counting a passage's ceiling here would report a cave as a building.
   */
  fun ceiling(): Double {
    var highest = Double.NaN
    for (i in 0 until count) {
      if (isRemoval(i)) continue
      if (highest.isNaN() || top[i] > highest) highest = top[i]
    }
    return highest
  }

  private companion object {
    /** A building's four, plus what may be carved through the same column. */
    const val CAPACITY = 8

    val AIR_ID = BlockType.AIR.id
  }
}

/**
 * The geometry of a mine head, in shares of the marker's radius and in metres.
 *
 * Its own object rather than four more constants in `TownStructures`' private companion, because a mine head is
 * the one structure something outside the materialiser needs the dimensions of: subtraction's test asserts what
 * a shaft does to a column, and asserting it against a copy of these numbers would be a test of the copy.
 */
object MineHead {

  /**
   * Share of the radius that is open shaft, then masonry apron. The rest is spoil.
   *
   * A mine's radius is 34 m (`HistorySim.MINE_RADIUS`), so the shaft is a little under seven metres across.
   * Wide for a shaft and deliberately so: at a metre per voxel a historically honest two-metre shaft is two
   * voxels, which reads as a chipped block rather than as a way in. It was 0.18 while the middle of the head was
   * a planked cover, where the same share described a platform rather than a hole.
   */
  const val SHAFT_SHARE = 0.10
  const val COLLAR_SHARE = 0.30

  const val COLLAR_HEIGHT = 1.4
  const val SPOIL_HEIGHT = 2.2

  /**
   * How far down a shaft goes, in metres.
   *
   * Deep enough to read as a shaft rather than as a pit, and no deeper: nothing is down there yet. When
   * passages arrive they will meet a shaft at their own elevation rather than at this one, so this is a length
   * and not a datum.
   */
  const val SHAFT_DEPTH = 24.0

  /**
   * Metres the shaft's void stands above the apron over it.
   *
   * Must exceed one voxel, which is what guarantees the surface voxel is removed rather than left as a lid over
   * the hole - see `TownStructures.mineColumn`.
   */
  const val SHAFT_HEADROOM = 1.5
}

/**
 * Everything towns and history put on top of the ground, as blocks: floor slabs, fortifications, wall
 * circuits, and the residue of settlements that are no longer there.
 *
 * ### Why these are blocks and not terrain
 *
 * The same reason a bridge deck is. A heightfield has one height per column, and a keep is a floor with air
 * above it and a roof above that - three surfaces in one column. The vector tier gets the footprint and floor
 * level right, to sub-metre precision and identically from either side of a chunk border, and this turns that
 * into masonry.
 *
 * ### Why most buildings are no longer any of it
 *
 * An ordinary building - a house, a shop, a temple - is a `PropKind.BUILDING` now rather than a shell of
 * blocks, on the argument that took trees and mana crystals out of the palette first: a thing a player can
 * enter, own or destroy needs somewhere to keep that state, and a voxel is a byte. What is left here is the
 * worked stone that genuinely is terrain - the slab a building stands on, and the fortifications a town wall
 * is made of, which have to stop an arrow rather than hold a shopkeeper.
 *
 * Nothing here is chunk-seeded. Every voxel is a function of the column's world position and the feature's
 * own immutable attributes, which is what makes two chunks agree about the wall running between them. The
 * one place randomness appears - rubble scatter in a ruin - hashes the *world* position, exactly as
 * [OreVeins] does, and for the same reason.
 */
class TownStructures(features: List<VectorFeature>, private val seed: Long) {

  private class Structure(
    val footprint: FootprintFeature,
    val function: BuildingFunction,
    val storeys: Int,
    val floor: Double,
    val roofShape: RoofShape,
    val door: Vec2d
  ) {
    val eave: Double get() = floor + storeys * STOREY_HEIGHT

    /**
     * Whether this building is built out of blocks rather than emitted as a prop.
     *
     * True for fortifications only - a keep and a wall tower are part of the wall circuit, and a circuit has
     * to be standing geometry a player cannot walk through or shoot over. Every other building is a
     * `PropKind.BUILDING` now; see `BuildingProps`.
     */
    val voxelised: Boolean get() = function == BuildingFunction.FORTIFICATION
  }

  private class Wall(
    val feature: MarkerFeature,
    val baseChannel: Int,
    val heightChannel: Int,
    val thicknessChannel: Int,
    val block: BlockType
  )

  private class Site(
    val kind: SiteKind,
    val position: Vec2d,
    val radius: Double,
    val decay: Double,
    val salt: Long,
    /** The Order that raised it, for a [SiteKind.SHRINE]. Null for every other kind. */
    val faction: Faction? = null
  )

  private val buildings: List<Structure> = features
    .asSequence()
    .filter { it.kind == FeatureKind.BUILDING }
    .filterIsInstance<FootprintFeature>()
    .mapNotNull { footprint ->
      runCatching {
        Structure(
          footprint = footprint,
          function = BuildingFunction.entries[
            footprint.attribute(BuildingChannels.FUNCTION).toInt()
          ],
          storeys = footprint.attribute(BuildingChannels.STOREYS).toInt().coerceIn(1, 8),
          floor = footprint.attribute(BuildingChannels.FLOOR_ELEVATION),
          roofShape = RoofShape.entries[footprint.attribute(BuildingChannels.ROOF_SHAPE).toInt()],
          door = Vec2d(
            footprint.attribute(BuildingChannels.DOOR_X),
            footprint.attribute(BuildingChannels.DOOR_Y)
          )
        )
      }.getOrNull()
    }
    .toList()

  private val walls: List<Wall> = features
    .asSequence()
    .filter { it.kind == FeatureKind.TOWN_WALL }
    .filterIsInstance<MarkerFeature>()
    .mapNotNull { feature ->
      runCatching {
        Wall(
          feature = feature,
          baseChannel = feature.channel(WallChannels.BASE_ELEVATION),
          heightChannel = feature.channel(WallChannels.HEIGHT),
          thicknessChannel = feature.channel(WallChannels.HALF_THICKNESS),
          block = BlockType.of(feature.stations!!.valueAt(feature.channel(WallChannels.BLOCK), 0).toInt())
        )
      }.getOrNull()
    }
    .toList()

  /**
   * Street centrelines with their carriageway half-widths, for paving.
   *
   * A street is a `REPLACE`-blended heightfield feature, so it levels the ground it runs over and then leaves
   * it *grass*, because the surface cap comes from the biome. On a map of a town that made every street
   * invisible - readable only as the gap between two rows of buildings - which is both wrong and the sort of
   * wrong that is easy to mistake for a layout that failed.
   */
  private val streets: List<Pair<PolylineFeature, Int>> = features
    .asSequence()
    .filter { it.kind == FeatureKind.STREET }
    .filterIsInstance<PolylineFeature>()
    .mapNotNull { street ->
      val channel = runCatching { street.stations.channel(Profiles.CHANNEL_HALF_WIDTH) }.getOrNull()
      if (channel == null) null else street to channel
    }
    .toList()

  private val sites: List<Site> = features
    .asSequence()
    .filter { it.kind in SITE_KINDS }
    .filterIsInstance<PointMarker>()
    .mapNotNull { marker ->
      // Exhaustive, and it was not: this used to end in `else -> SiteKind.MONUMENT`, so a new site kind
      // would compile cleanly and materialise as a stone obelisk. The three `when (SiteKind)` expressions
      // elsewhere are compile errors when a kind is added, which is the whole point of writing them without
      // an `else` - and this one quietly opted out of that protection. `kindOf` returns null for anything
      // not in SITE_KINDS, so adding a kind to one list without the other drops the site rather than
      // disguising it.
      val kind = kindOf(marker.kind) ?: return@mapNotNull null

      runCatching {
        Site(
          kind = kind,
          position = marker.position,
          radius = marker.attribute(SiteChannels.RADIUS),
          decay = marker.attribute(SiteChannels.DECAY).coerceIn(0.0, 1.0),
          salt = marker.id.value,
          /*
           * Read **only for a shrine**, which is the only kind it means anything for - and that condition is
           * load-bearing rather than an optimisation.
           *
           * The enclosing `runCatching` drops the entire site when anything throws, so a channel read
           * unconditionally here becomes a requirement on every marker any caller ever builds. Reading this one
           * without the guard cost three `SubtractionTest` cases and one `VegetationTest` case, all of which
           * hand-build a `MINE` marker carrying only `RADIUS` and `DECAY`: `attribute` threw, the mine was
           * silently dropped, and the failure surfaced as "the shaft has a lid on it" with nothing anywhere
           * pointing at a missing channel. `SiteChannels.ELEVATION`'s KDoc predicted exactly this - "the caller
           * that wrapped it in `runCatching` to cope would then swallow a genuinely missing channel too" - and
           * this is that caller.
           *
           * `HistoryStage` writes the channel on every site marker regardless, for the reason that KDoc gives.
           * What this guard says is narrower and compatible: the *reader* depends on it only where it is used.
           *
           * `getOrNull` rather than a bare index because the ordinal is a category - written as a `Double`,
           * never interpolated - and an out-of-range value should leave a plain cairn rather than throw a
           * whole chunk's materialisation away.
           */
          faction = if (kind == SiteKind.SHRINE) {
            Faction.entries.getOrNull(marker.attribute(SiteChannels.Faction).toInt())
          } else {
            null
          }
        )
      }.getOrNull()
    }
    .toList()

  private class AtonementShrine(val position: Vec2d, val radius: Double)

  private val atonementShrines: List<AtonementShrine> = features
    .asSequence()
    .filter { it.kind == FeatureKind.ATONEMENT_SHRINE }
    .filterIsInstance<PointMarker>()
    .map { AtonementShrine(it.position, it.attribute(AtonementShrineChannels.RADIUS)) }
    .toList()

  val isEmpty
    get() = buildings.isEmpty() && walls.isEmpty() && sites.isEmpty() && streets.isEmpty() &&
      atonementShrines.isEmpty()

  /**
   * The paving over one column, or null where the ground keeps whatever the biome gave it.
   *
   * Replaces the surface cap rather than adding a span, because a street is not a structure standing on the
   * ground - it *is* the ground, worked. Only the carriageway is paved and not the shoulder, so the kerb is
   * where the material changes, which is what makes a street read as a street from above.
   */
  /**
   * Whether a building stands within [margin] metres of this position.
   *
   * **Not [columnAt]'s footprint test widened.** That one decides where masonry goes and keeps the bare
   * rectangle; this one answers a question about the ground *beside* a building - the yard, the verge, the
   * gap between two neighbours - which no feature describes because nothing is built on it.
   */
  val hasBuildings: Boolean get() = buildings.isNotEmpty()

  fun nearBuilding(worldX: Double, worldY: Double, margin: Double): Boolean {
    for (structure in buildings) {
      if (structure.footprint.within(worldX, worldY, margin)) return true
    }
    return false
  }

  fun pavingAt(worldX: Double, worldY: Double): BlockType? {
    if (streets.isEmpty()) return null

    val at = Vec2d(worldX, worldY)
    for ((street, channel) in streets) {
      // The feature's own bbox, which `PolylineFeature` already expanded by its corridor: a street's
      // corridor is carriageway plus shoulder, so this is always wider than the carriageway test below needs.
      if (!street.bbox.contains(worldX, worldY)) continue

      val projection = street.centerline.project(at)
      if (projection.beyondEnd) continue
      if (projection.distance > street.stations.sample(channel, projection.u)) continue

      return BlockType.COBBLESTONE
    }

    return null
  }

  /**
   * Fills [into] with every span of worked material over one column.
   *
   * @param ground terrain height of this column, after every feature including the building pads. Structures
   *   stand on it, so a plinth is the gap between it and a floor the pad could not quite reach.
   * @param into an already-cleared buffer. This does **not** clear it: one buffer now serves several
   *   producers over the same column, so clearing belongs to whoever owns the column rather than to each
   *   producer in turn, where the second would erase the first.
   */
  fun columnAt(worldX: Double, worldY: Double, ground: Double, into: StructureSpans) {
    for (structure in buildings) {
      if (!structure.footprint.contains(worldX, worldY)) continue
      buildingColumn(structure, worldX, worldY, ground, into)
      // One building per column. Footprints do not overlap - lots do not - so the first hit is the answer,
      // and continuing would let a stray overlap write two roofs into the same air.
      break
    }

    for (wall in walls) {
      wallColumn(wall, worldX, worldY, into)
    }

    for (site in sites) {
      siteColumn(site, worldX, worldY, ground, into)
    }

    for (shrine in atonementShrines) {
      atonementShrineColumn(shrine, worldX, worldY, ground, into)
    }
  }

  // --- Buildings ------------------------------------------------------------------------------------

  /**
   * One column of a building: its floor slab, and for a fortification the walls and roof as well.
   *
   * ### Why most of a building is no longer here
   *
   * This used to raise every building out of blocks - plinth, wall ring, doorway lintel, roof. A building is
   * an **entity** now, the same way a tree and a mana crystal became entities: something a player can enter,
   * own, burn down and have the world remember, none of which a voxel can hold. `BuildingProps` emits it, and
   * the wall/roof materials that used to be `BlockType`s ride along as [net.bestia.worldgen.civ.WallMaterial]
   * and [net.bestia.worldgen.civ.RoofMaterial] attributes.
   *
   * **The floor slab stays, and that half is deliberate.** The lot pad grades the ground but cannot always
   * level it, which is what the plinth was for; without a slab a building entity would stand over a hole on
   * any slope the pad could not flatten. A floor is also walkable ground in a way a wall is not, so this is
   * the half that was genuinely terrain all along.
   *
   * Fortifications are the exception and stay blocks entirely - see [Structure.voxelised].
   *
   * The wall ring is decided in the footprint's own axes, so a building at an angle has square corners
   * rather than the stepped diagonal a world-axis test would give it.
   */
  private fun buildingColumn(
    structure: Structure,
    worldX: Double,
    worldY: Double,
    ground: Double,
    into: StructureSpans
  ) {
    // The floor slab, and the plinth under it where the pad could not level the ground all the way.
    into.add(min(ground, structure.floor) - SLAB_THICKNESS, structure.floor, BlockType.MASONRY)

    if (!structure.voxelised) return

    val footprint = structure.footprint
    val dx = worldX - footprint.center.x
    val dy = worldY - footprint.center.y
    val along = dx * footprint.bearing.x + dy * footprint.bearing.y
    val across = -dx * footprint.bearing.y + dy * footprint.bearing.x

    val inWall = abs(along) > footprint.halfLength - WALL_THICKNESS ||
        abs(across) > footprint.halfWidth - WALL_THICKNESS

    if (inWall) {
      if (isDoorway(structure, along, across)) {
        // A lintel over the opening rather than no wall at all, so the building is not open to the eaves.
        into.add(structure.floor + DOOR_HEIGHT, structure.eave, BlockType.MASONRY)
      } else {
        into.add(structure.floor, structure.eave, BlockType.MASONRY)
      }
    }

    // A roof over every column of the footprint, wall or not: that is what makes it a building rather than
    // a walled yard.
    val rise = roofRise(structure, along, across)
    val ridge = structure.eave + rise
    into.add(ridge - ROOF_THICKNESS, ridge, BlockType.MASONRY)
  }

  /**
   * How far the roof rises above the eaves at this column.
   *
   * A gable rises across the short axis and is flat along the long one, which is what makes a row of
   * gable-fronted plots read as a row of gables. A hip rises towards a point, so a broad-fronted temple
   * does not present a blank triangle to the street.
   */
  private fun roofRise(structure: Structure, along: Double, across: Double): Double {
    val footprint = structure.footprint
    return when (structure.roofShape) {
      RoofShape.FLAT -> PARAPET
      RoofShape.GABLE ->
        pitchFor(footprint.halfWidth) * (footprint.halfWidth - abs(across)).coerceAtLeast(0.0)
      RoofShape.HIP -> pitchFor(min(footprint.halfWidth, footprint.halfLength)) * min(
        (footprint.halfWidth - abs(across)).coerceAtLeast(0.0),
        (footprint.halfLength - abs(along)).coerceAtLeast(0.0)
      )
    }
  }

  /**
   * Rise per metre of run, shallowed on a wide span so the ridge does not become a spike.
   *
   * A fixed pitch is fine while every building is the same width and stops being fine the moment they are not:
   * at forty degrees a six-metre house has a ridge 2.7 m above its eaves, and a twenty-metre market hall would
   * have one 8.8 m up - taller than the building under it, and a shape no pre-industrial carpenter would frame
   * because no timber spans it.
   *
   * Capping the *pitch* rather than the *rise* is what keeps this a roof: capping the rise flat-tops the ridge
   * into a mesa, whereas a shallower pitch is exactly what wide-span roofs actually have.
   */
  private fun pitchFor(span: Double): Double =
    if (span <= 0.0) ROOF_PITCH else min(ROOF_PITCH, MAX_ROOF_RISE / span)

  /**
   * Whether this column is the doorway.
   *
   * The door sits at the middle of whichever face the lot's street is on, which the building recorded as a
   * bearing. Deciding *which face* is a branch on a float, so the comparison goes through [Quantize] - the
   * discipline from the architecture document applied to something small: two chunks that disagree about
   * which face the door is on would put a doorway in one and a wall in the other.
   */
  private fun isDoorway(structure: Structure, along: Double, across: Double): Boolean {
    val footprint = structure.footprint
    val doorAlong = structure.door.x * footprint.bearing.x + structure.door.y * footprint.bearing.y
    val doorAcross = -structure.door.x * footprint.bearing.y + structure.door.y * footprint.bearing.x

    return if (Quantize.toFixed(abs(doorAlong)) >= Quantize.toFixed(abs(doorAcross))) {
      // On an end face: the door's own side of it, centred across.
      along * doorAlong > 0.0 &&
          abs(along) > footprint.halfLength - WALL_THICKNESS &&
          abs(across) <= DOOR_HALF_WIDTH
    } else {
      across * doorAcross > 0.0 &&
          abs(across) > footprint.halfWidth - WALL_THICKNESS &&
          abs(along) <= DOOR_HALF_WIDTH
    }
  }

  // --- Walls ----------------------------------------------------------------------------------------

  /**
   * One column of a town wall, with crenellations.
   *
   * The merlon pattern is a function of quantised arc length, so the same metre of wall is a merlon from
   * either side of a chunk border. Taking it from the raw float would give two chunks different answers at
   * the boundary between two merlons and leave a one-voxel notch in the parapet.
   */
  private fun wallColumn(wall: Wall, worldX: Double, worldY: Double, into: StructureSpans) {
    val stations = wall.feature.stations ?: return
    val line = wall.feature.centerline
    if (!line.bbox.expanded(MAX_WALL_HALF_THICKNESS).contains(worldX, worldY)) return

    val projection = line.project(Vec2d(worldX, worldY))
    val halfThickness = stations.sample(wall.thicknessChannel, projection.u)
    if (projection.distance > halfThickness) return
    if (projection.beyondEnd) return

    val base = stations.sample(wall.baseChannel, projection.u)
    val height = stations.sample(wall.heightChannel, projection.u)

    val merlon = (Quantize.toFixed(projection.s / MERLON_PERIOD, 1.0) % 2L) == 0L
    val top = base + if (merlon) height else height - CRENEL_DROP

    into.add(base - WALL_FOOTING, top, wall.block)
  }

  // --- What history left behind ---------------------------------------------------------------------

  private fun siteColumn(
    site: Site,
    worldX: Double,
    worldY: Double,
    ground: Double,
    into: StructureSpans
  ) {
    val dx = worldX - site.position.x
    val dy = worldY - site.position.y
    val distance = sqrt(dx * dx + dy * dy)
    if (distance > site.radius) return

    when (site.kind) {
      SiteKind.RUIN -> ruinColumn(site, worldX, worldY, ground, distance, into)
      SiteKind.ASH_RUIN -> ashRuinColumn(site, worldX, worldY, ground, distance, into)
      SiteKind.TOMB -> tombColumn(site, ground, distance, into)
      SiteKind.MONUMENT -> monumentColumn(site, ground, distance, into)
      SiteKind.MINE -> mineColumn(site, ground, distance, into)
      SiteKind.MONASTERY -> monasteryColumn(site, worldX, worldY, ground, into)
      SiteKind.FORT -> fortColumn(site, ground, distance, into)
      SiteKind.LIGHTHOUSE -> lighthouseColumn(site, ground, distance, into)
      SiteKind.WOUND -> woundColumn(site, ground, distance, into)
      SiteKind.SHRINE -> shrineColumn(site, ground, distance, into)
      SiteKind.SANCTUARY -> sanctuaryColumn(site, ground, distance, into)
      SiteKind.SEAL -> sealColumn(site, ground, distance, into)
      // A lair is where the zone puts the beast; the cave or the wilds around it are the place, not masonry.
      SiteKind.LAIR -> Unit
      // A battlefield is bones and rusted iron in the grass, which is a scatter pass rather than a structure.
      SiteKind.BATTLEFIELD -> Unit
      // A hoard is a marker for whatever spawns the treasure, not masonry. It is also *underground*, and this
      // method only ever writes spans relative to the ground - so building anything for it here would put a
      // chest on the hillside above the cave rather than in it. See FeatureKind.CAVE_HOARD.
      SiteKind.HOARD -> Unit
    }
  }

  /**
   * A ruin field: scattered rubble, with the occasional stub of standing wall.
   *
   * Density falls with distance from the centre and with decay, so a town razed a century ago still has
   * walls and one razed nine hundred years ago is a scatter of stone in the grass. That the decay is a
   * *stored* number rather than recomputed from the year is what lets the materialiser be a pure function
   * of the marker.
   */
  private fun ruinColumn(
    site: Site,
    worldX: Double,
    worldY: Double,
    ground: Double,
    distance: Double,
    into: StructureSpans
  ) {
    val density = (1.0 - distance / site.radius) * (1.0 - site.decay * DECAY_THINNING)
    val roll = GenRng.hashUnit(
      seed, site.salt,
      Math.round(worldX * SCATTER_QUANTISE),
      Math.round(worldY * SCATTER_QUANTISE)
    )
    if (roll > density * RUBBLE_COVERAGE) return

    // A second, much rarer roll decides a standing stub. Two rolls rather than a height curve, because a
    // ruin is mostly ankle-deep with a few walls in it and a curve gives every pile the same shape.
    val standing = GenRng.hashUnit(
      seed, site.salt + 1,
      Math.round(worldX * SCATTER_QUANTISE),
      Math.round(worldY * SCATTER_QUANTISE)
    ) < STANDING_CHANCE * (1.0 - site.decay)

    // A standing stub is masonry; what has fallen is gravel. `RUBBLE` was its own block for exactly this,
    // "distinct from GRAVEL so a ruin reads as worked stone, not scree" - and a collapsed wall *is* scree, so
    // losing the distinction costs a shade of grey and no meaning. The stub beside it is what says a town was
    // here.
    val height = if (standing) STUB_HEIGHT * (1.0 - site.decay * 0.5) else RUBBLE_HEIGHT
    into.add(ground - SLAB_THICKNESS, ground + height, if (standing) BlockType.MASONRY else BlockType.GRAVEL)
  }

  /**
   * A town under a volcano's ash: a shallow dome of it, with the odd wall still standing at the edges.
   *
   * A **fill** rather than a scatter, which is the whole difference from [ruinColumn]. A razed town is a field of
   * rubble you can see the plan of; a buried one is ground - so this writes a continuous mound over the whole
   * radius, in the shape [tombColumn] already uses for a barrow, and what a player finds is a hill with masonry
   * poking out of the rim of it.
   *
   * `DIRT` and not a new ash block, for the same reason there is no ash raster: a thousand-year-old ash blanket
   * *is* soil. Tephra weathers into unusually fertile ground within centuries, so the honest mark of a historic
   * eruption is good farmland with a town under it rather than a grey desert - and it costs no palette bump.
   *
   * The standing stubs are at a third of a ruin field's chance and only outside the inner half, because the
   * middle of the town is under the deepest part of the ash. That is the observable that tells this apart from a
   * barrow at a glance: a barrow is clean and this one has a street corner sticking out of it.
   */
  private fun ashRuinColumn(
    site: Site,
    worldX: Double,
    worldY: Double,
    ground: Double,
    distance: Double,
    into: StructureSpans
  ) {
    val fraction = distance / site.radius
    val depth = ASH_DEPTH * (1.0 - fraction * fraction) * (1.0 - site.decay * ASH_SETTLING)
    if (depth <= 0.0) return

    into.add(ground - SLAB_THICKNESS, ground + depth, BlockType.DIRT)

    // Beyond the inner half only, where the blanket is thin enough for anything to show through it.
    if (fraction <= ASH_BURIED_SHARE) return

    val standing = GenRng.hashUnit(
      seed, site.salt + 1,
      Math.round(worldX * SCATTER_QUANTISE),
      Math.round(worldY * SCATTER_QUANTISE)
    ) < STANDING_CHANCE * ASH_STANDING_SHARE * (1.0 - site.decay)

    if (standing) {
      into.add(ground - SLAB_THICKNESS, ground + depth + STUB_HEIGHT * (1.0 - site.decay * 0.5), BlockType.MASONRY)
    }
  }

  /** A barrow: an earth mound with a stone doorway in it. */
  private fun tombColumn(site: Site, ground: Double, distance: Double, into: StructureSpans) {
    val fraction = distance / site.radius
    val mound = TOMB_HEIGHT * (1.0 - fraction * fraction) * (1.0 - site.decay * 0.4)
    if (mound <= 0.0) return

    val material = if (distance < site.radius * TOMB_DOORWAY_SHARE) BlockType.MASONRY else BlockType.DIRT
    into.add(ground - SLAB_THICKNESS, ground + mound, material)
  }

  /** A standing monument: a stepped plinth with a shaft on it. */
  /** A cult's idol at the centre of a paved floor, flush with the ground so it reads as a place, not a building. */
  private fun sanctuaryColumn(site: Site, ground: Double, distance: Double, into: StructureSpans) {
    val fraction = distance / site.radius
    when {
      fraction < SANCTUARY_IDOL_SHARE ->
        into.add(ground - SLAB_THICKNESS, ground + SANCTUARY_IDOL_HEIGHT * (1.0 - site.decay * 0.4), BlockType.MASONRY)

      fraction < SANCTUARY_FLOOR_SHARE -> into.add(ground - SLAB_THICKNESS, ground, BlockType.MASONRY)
    }
  }

  /** A plinth for the crystal inside a low ring of stone. The crystal itself is a prop, so it can be broken. */
  private fun sealColumn(site: Site, ground: Double, distance: Double, into: StructureSpans) {
    val fraction = distance / site.radius
    when {
      fraction < SEAL_PLINTH_SHARE -> into.add(ground - SLAB_THICKNESS, ground + SEAL_PLINTH_HEIGHT, BlockType.MASONRY)
      fraction >= SEAL_RING_INNER -> into.add(ground - SLAB_THICKNESS, ground + SEAL_RING_HEIGHT, BlockType.MASONRY)
    }
  }

  private fun monumentColumn(site: Site, ground: Double, distance: Double, into: StructureSpans) {
    if (distance < site.radius * MONUMENT_SHAFT_SHARE) {
      into.add(ground - SLAB_THICKNESS, ground + MONUMENT_HEIGHT * (1.0 - site.decay * 0.3), BlockType.MASONRY)
    } else {
      into.add(ground - SLAB_THICKNESS, ground + MONUMENT_PLINTH, BlockType.MASONRY)
    }
  }

  /**
   * A mine head: an open shaft cut through a masonry apron, with a spoil heap round it.
   *
   * **This is the first thing in the world that is a hole.** It used to be a planked cover, and the KDoc here
   * used to explain that the cover was a limitation rather than a choice: an earlier version added a span six
   * metres below the surface intending a shaft, and `probe -Pon=mine` showed the middle of the mine head as
   * undisturbed grass, because [StructureSpans] could only add. Subtraction is why that paragraph is gone.
   *
   * The apron is a **disc and not a ring**, and the shaft is then cut through it. That is how a shaft head is
   * actually built - the collar is not a kerb somebody laid around a hole, it is a floor with a hole in it - and
   * it is also what makes this column the case `ChunkMaterializer.carve` is ordered for: one column both adds
   * and removes, so the removal has to be applied after every addition or the shaft would be filled in by its
   * own collar.
   */
  private fun mineColumn(site: Site, ground: Double, distance: Double, into: StructureSpans) {
    val fraction = distance / site.radius

    if (fraction < MineHead.COLLAR_SHARE) {
      into.add(
        ground - SLAB_THICKNESS,
        ground + MineHead.COLLAR_HEIGHT * (1.0 - site.decay * 0.5),
        BlockType.MASONRY
      )

      if (fraction < MineHead.SHAFT_SHARE) {
        // The ceiling is above the apron and therefore above the ground, deliberately. A void whose ceiling
        // stops at the surface keeps the voxel the surface falls inside - see `carve`, where the ceiling rounds
        // down so that no derived reader finds a standable floor inside rock - and that leftover voxel is a lid.
        // Which is to say: a shaft that stops at ground level is the covered shaft this replaced.
        into.remove(
          ground - MineHead.SHAFT_DEPTH,
          ground + MineHead.COLLAR_HEIGHT + MineHead.SHAFT_HEADROOM
        )
      }
    } else {
      // Spoil: highest just outside the collar and tailing off, because that is where the barrows tipped it.
      val spoil = MineHead.SPOIL_HEIGHT * (1.0 - fraction) * (1.0 - site.decay * 0.3)
      if (spoil > 0.0) into.add(ground - SLAB_THICKNESS, ground + spoil, BlockType.GRAVEL)
    }
  }

  /**
   * A cloister: a walled square with a range of buildings on it and a garth in the middle.
   *
   * Square rather than round, which is what makes it read as built rather than as a landform - and the open
   * middle is the point of a cloister, so the garth is left as ground.
   */
  private fun monasteryColumn(
    site: Site,
    worldX: Double,
    worldY: Double,
    ground: Double,
    into: StructureSpans
  ) {
    // Chebyshev distance, so the outline is a square. Cheap, and it is the only place in this file that wants one.
    val square = max(abs(worldX - site.position.x), abs(worldY - site.position.y))
    if (square > site.radius) return

    val fraction = square / site.radius
    val decay = 1.0 - site.decay * 0.6

    when {
      fraction > MONASTERY_WALL_SHARE ->
        into.add(ground - WALL_FOOTING, ground + MONASTERY_WALL_HEIGHT * decay, BlockType.MASONRY)

      // Masonry throughout, where the range used to be rendered plaster and its roof tile. Those two blocks
      // existed to build houses out of and went with the houses; a monastery is a history site rather than a
      // town building, so it stays voxels, but it stays them in the one worked stone left.
      fraction > MONASTERY_RANGE_SHARE -> {
        into.add(ground - SLAB_THICKNESS, ground + MONASTERY_RANGE_HEIGHT * decay, BlockType.MASONRY)
        into.add(
          ground + MONASTERY_RANGE_HEIGHT * decay,
          ground + MONASTERY_RANGE_HEIGHT * decay + ROOF_THICKNESS,
          BlockType.MASONRY
        )
      }

      // The garth. Deliberately nothing: an open square of grass with a cloister round it.
      else -> Unit
    }
  }

  /** A fort: a curtain wall with a solid keep in the middle of it. */
  private fun fortColumn(site: Site, ground: Double, distance: Double, into: StructureSpans) {
    val fraction = distance / site.radius
    val decay = 1.0 - site.decay * 0.7

    when {
      fraction > FORT_CURTAIN_SHARE ->
        into.add(ground - WALL_FOOTING, ground + FORT_CURTAIN_HEIGHT * decay, BlockType.MASONRY)

      fraction < FORT_KEEP_SHARE ->
        into.add(ground - SLAB_THICKNESS, ground + FORT_KEEP_HEIGHT * decay, BlockType.MASONRY)

      // The bailey: the open ground between keep and curtain, which is what a fort is mostly made of.
      else -> Unit
    }
  }

  /** A lighthouse: a tapering masonry tower on a stone base. */
  private fun lighthouseColumn(site: Site, ground: Double, distance: Double, into: StructureSpans) {
    val fraction = distance / site.radius

    if (fraction > LIGHTHOUSE_BASE_SHARE) {
      into.add(ground - SLAB_THICKNESS, ground + LIGHTHOUSE_BASE_HEIGHT, BlockType.MASONRY)
      return
    }

    // Taper: full height at the centre, falling to the base height at the tower's edge. A cylinder of this
    // height would read as a chimney, and the taper is most of what says "lighthouse".
    val taper = 1.0 - (fraction / LIGHTHOUSE_BASE_SHARE)
    val height = LIGHTHOUSE_BASE_HEIGHT + (LIGHTHOUSE_HEIGHT - LIGHTHOUSE_BASE_HEIGHT) * taper
    into.add(ground - SLAB_THICKNESS, ground + height * (1.0 - site.decay * 0.4), BlockType.MASONRY)
  }

  /**
   * A wound: a ring of thrown-up blighted earth, with a field of crystal spires standing inside it as props.
   *
   * ### The rampart is all the voxels there are
   *
   * The spires used to be written here as `MANA_CRYSTAL_LARGE` voxels off a lattice this file kept for itself,
   * deliberately duplicating `CrystalScatter`'s shape because the two disagreed about their *input* - that one
   * is driven by the corruption raster and this by one marker's radius. Both are props now, and the
   * duplication that was worth keeping while they were voxels is what makes them two `PropKind`s rather than
   * one: [spireAt]'s lattice is seven metres against the crystal lattice's eleven, so a shared kind would give
   * two objects one name. See [spireProps].
   *
   * ### Why there is no crater
   *
   * The obvious shape is a bowl, and it was tried. A `remove` span carves the ground away, but the crystals
   * inside a wound are planted from the **heightfield** surface upward and know nothing about sites - so
   * carving the ground out from under them leaves every one of them in mid-air over the hole. That argument
   * survives the move to props unchanged, because a prop's ground comes from the same column heights. A
   * rampart costs no veto two files away and reads as an impact just as well, which is why this is the one
   * site that adds *outward* rather than downward.
   */
  private fun woundColumn(site: Site, ground: Double, distance: Double, into: StructureSpans) {
    val fraction = distance / site.radius
    if (fraction <= WOUND_RAMPART_SHARE) return

    // A hump rather than a step: zero where the crystal field ends, highest between there and the rim, and
    // back to zero at the radius so the wound does not end in a wall.
    val across = (fraction - WOUND_RAMPART_SHARE) / (1.0 - WOUND_RAMPART_SHARE)
    val height = WOUND_RAMPART_HEIGHT * sin(Math.PI * across)
    if (height > 0.0) into.add(ground - SLAB_THICKNESS, ground + height, BlockType.BLIGHTED_DIRT)
  }

  /**
   * One of three structures, chosen by which Order raised the shrine.
   *
   * This is the one place the order-on-a-channel design has to earn itself, so it is worth saying what the three
   * are and why they are distinguishable at a metre per voxel - which is the resolution that decides whether a
   * player can tell them apart at all:
   *
   * - **Chaos** raises a **cairn**: one squat heap of blighted stone at the centre, no enclosure. It reads as
   *   something piled rather than built, which is the point - the Order that wants the ground opened does not
   *   put up architecture.
   * - **Eternity** raises a **ward stone**: a single tall pillar on a low plinth. The tallest of the three and
   *   the narrowest, so it is the one visible from a distance, which is what a boundary marker is for.
   * - **The Circle** raises a **circle**: a ring of standing stones with open ground inside. The only one with a
   *   hole in the middle, and at eighteen metres across that ring is four or five voxels thick with a clear
   *   interior - unmistakable from above and the reason the radius is not smaller.
   *
   * A null order builds the cairn. That is unreachable through `HistorySim`, which always sets one, and it is a
   * cairn rather than a throw because a missing discriminator should cost a player a slightly wrong pile of
   * rocks rather than a hole in the world where a chunk failed to materialise.
   */
  private fun shrineColumn(site: Site, ground: Double, distance: Double, into: StructureSpans) {
    val fraction = distance / site.radius
    // Weathering, gentler than a fort's: these are single stones and a heap, and there is nothing in them to
    // fall down. What decay takes is height, not integrity.
    val decay = 1.0 - site.decay * 0.35

    when (site.faction) {
      Faction.CIRCLE -> {
        // The ring only. Inside and outside it are open ground, which is what makes this shape read as a circle
        // rather than as a drum.
        if (fraction < SHRINE_RING_INNER || fraction > SHRINE_RING_OUTER) return
        into.add(ground - WALL_FOOTING, ground + SHRINE_RING_HEIGHT * decay, BlockType.MASONRY)
      }

      Faction.ETERNITY -> when {
        fraction < SHRINE_PILLAR_SHARE ->
          into.add(ground - SLAB_THICKNESS, ground + SHRINE_PILLAR_HEIGHT * decay, BlockType.MASONRY)

        fraction < SHRINE_PLINTH_SHARE ->
          into.add(ground - SLAB_THICKNESS, ground + SHRINE_PLINTH_HEIGHT, BlockType.MASONRY)

        else -> Unit
      }

      // Chaos, and the fallback. A dome of blighted stone: highest at the centre and tapering to nothing, so it
      // is a heap rather than a building.
      Faction.CHAOS, null -> {
        if (fraction > SHRINE_CAIRN_SHARE) return
        val across = fraction / SHRINE_CAIRN_SHARE
        val height = SHRINE_CAIRN_HEIGHT * decay * sqrt(1.0 - across * across)
        if (height > 0.0) into.add(ground - SLAB_THICKNESS, ground + height, BlockType.GRAVEL)
      }
    }
  }

  /**
   * A Shrine of Atonement: a round platform, an obsidian pillar on each diagonal, and a dais in the middle.
   *
   * The dais is left bare because the zone raises the shrine itself on it as an entity.
   */
  private fun atonementShrineColumn(
    shrine: AtonementShrine,
    worldX: Double,
    worldY: Double,
    ground: Double,
    into: StructureSpans
  ) {
    val dx = worldX - shrine.position.x
    val dy = worldY - shrine.position.y
    val fraction = sqrt(dx * dx + dy * dy) / shrine.radius
    if (fraction > 1.0) return

    val platformTop = ground + ATONEMENT_PLATFORM_HEIGHT
    into.add(ground - SLAB_THICKNESS, platformTop, BlockType.MASONRY)

    if (fraction < ATONEMENT_DAIS_SHARE) {
      into.add(platformTop, platformTop + ATONEMENT_DAIS_HEIGHT, BlockType.MASONRY)
      return
    }

    // Every pillar centre sits at (±offset, ±offset), so folding into one quadrant tests all four at once.
    val offset = ATONEMENT_PILLAR_RING * shrine.radius / sqrt(2.0)
    val pillarX = abs(dx) - offset
    val pillarY = abs(dy) - offset
    val pillarRadius = ATONEMENT_PILLAR_SHARE * shrine.radius
    if (pillarX * pillarX + pillarY * pillarY <= pillarRadius * pillarRadius) {
      into.add(platformTop, platformTop + ATONEMENT_PILLAR_HEIGHT, BlockType.OBSIDIAN)
    }
  }

  /**
   * The spire one lattice cell of one wound holds, or null.
   *
   * A pure function of the cell and the site, so a column and a chunk reach the same verdict about the same
   * spire without either seeing the other's work.
   */
  private fun spireAt(site: Site, cellX: Long, cellY: Long): Spire? {
    val hash = GenRng.hash(seed, site.salt, cellX, cellY)

    // Off the cell's own origin and never off a queried position, or the spire moves as neighbouring
    // columns ask about it.
    val originX = cellX * WOUND_SPIRE_UNITS / Quantize.PER_METRE
    val originY = cellY * WOUND_SPIRE_UNITS / Quantize.PER_METRE
    val jitter = WOUND_SPIRE_SPACING * WOUND_SPIRE_JITTER
    val spireX = originX + WOUND_SPIRE_SPACING * 0.5 + (GenRng.unit(GenRng.mix64(hash xor 0x51L)) - 0.5) * jitter
    val spireY = originY + WOUND_SPIRE_SPACING * 0.5 + (GenRng.unit(GenRng.mix64(hash xor 0x52L)) - 0.5) * jitter

    // Denser and taller towards the centre, so the field has a middle. Measured at the spire rather than at
    // the column, which is the same column here - saying so is what keeps it correct if the cell ever grows.
    val toCentre = sqrt(
      (spireX - site.position.x) * (spireX - site.position.x) +
          (spireY - site.position.y) * (spireY - site.position.y)
    ) / site.radius
    if (toCentre > WOUND_RAMPART_SHARE) return null

    val inward = 1.0 - toCentre / WOUND_RAMPART_SHARE
    if (GenRng.unit(GenRng.mix64(hash xor 0x53L)) >= WOUND_SPIRE_DENSITY * inward) return null

    val height = WOUND_SPIRE_MIN_HEIGHT +
        (WOUND_SPIRE_MAX_HEIGHT - WOUND_SPIRE_MIN_HEIGHT) * inward *
        GenRng.unit(GenRng.mix64(hash xor 0x54L))

    return Spire(spireX, spireY, height)
  }

  /**
   * The crystal on each seal's plinth whose position falls inside one chunk. [bare] is the ground before
   * anything is built on it: the plinth stands on that ground, and `site` refuses ground that is built over.
   */
  fun sealCrystals(config: WorldConfig, chunk: ChunkPos, bare: PropSite, into: PropInstances) {
    for (seal in sites) {
      if (seal.kind != SiteKind.SEAL) continue
      val x = seal.position.x
      val y = seal.position.y
      if (config.chunkOf(x) != chunk.x || config.chunkOf(y) != chunk.y) continue

      val ground = bare.groundAt(x, y)
      if (ground.isNaN()) continue

      into.add(
        kind = PropKind.FIXTURE,
        identity = PropId.of(PropKind.FIXTURE, BuildingProps.cellOf(x), BuildingProps.cellOf(y)),
        x = x,
        y = y,
        ground = ground + SEAL_PLINTH_HEIGHT,
        heightM = FixtureKind.SEAL_CRYSTAL.heightM,
        radiusM = SEAL_CRYSTAL_RADIUS,
        halfWidthM = SEAL_CRYSTAL_RADIUS,
        yawRad = 0.0,
        flags = PropFlags.fixture(0),
        subKind = FixtureKind.SEAL_CRYSTAL.ordinal
      )
    }
  }

  /**
   * The wound spires whose own position falls inside one chunk, as props.
   *
   * A distinct [PropKind.WOUND_SPIRE] rather than a flag on [PropKind.MANA_CRYSTAL], because the two sit on
   * **different lattices**: `WOUND_SPIRE_SPACING` is seven metres against `CrystalParams.cellSize`'s eleven,
   * so their cell indices share an index space and one kind would give two different objects one name.
   *
   * Ownership is the spire's voxel column, in integers, for the reason `VegetationScatter.propsIn` gives.
   */
  fun spireProps(config: WorldConfig, chunk: ChunkPos, site: PropSite, into: PropInstances) {
    val wounds = sites.filter { it.kind == SiteKind.WOUND }
    if (wounds.isEmpty()) return

    val bounds = config.chunkBounds(chunk)
    val fromX = Math.floorDiv(Quantize.toFixed(bounds.minX), WOUND_SPIRE_UNITS)
    val untilX = Math.floorDiv(Quantize.toFixed(bounds.maxX), WOUND_SPIRE_UNITS) + 1
    val fromY = Math.floorDiv(Quantize.toFixed(bounds.minY), WOUND_SPIRE_UNITS)
    val untilY = Math.floorDiv(Quantize.toFixed(bounds.maxY), WOUND_SPIRE_UNITS) + 1

    val chunkSize = config.chunkSize.toLong()
    val firstOfThisChunk = into.count

    for (wound in wounds) {
      for (cellY in fromY until untilY) {
        for (cellX in fromX until untilX) {
          val spire = spireAt(wound, cellX, cellY) ?: continue

          if (Math.floorDiv(columnOf(spire.x), chunkSize).toInt() != chunk.x) continue
          if (Math.floorDiv(columnOf(spire.y), chunkSize).toInt() != chunk.y) continue

          val identity = PropId.of(PropKind.WOUND_SPIRE, cellX, cellY)

          // A cell inside two wounds' crystal fields would yield two spires with one name, and a name is
          // what a runtime keys stored state on. Only reachable where two wounds overlap - which no world
          // sampled has - so it is a guard rather than a mechanism, and it costs a scan of a handful of
          // props only on a chunk that a second wound also reaches.
          if (wounds.size > 1 && claimed(into, firstOfThisChunk, identity)) continue

          val ground = site.groundAt(spire.x, spire.y)
          if (ground.isNaN()) continue

          into.add(
            kind = PropKind.WOUND_SPIRE,
            identity = identity,
            x = spire.x,
            y = spire.y,
            ground = ground,
            heightM = spire.height,
            flags = PropFlags.BLIGHTED or PropFlags.LARGE
          )
        }
      }
    }
  }

  private fun claimed(into: PropInstances, from: Int, identity: Long): Boolean {
    for (i in from until into.count) if (into.identityAt(i) == identity) return true
    return false
  }

  private fun columnOf(world: Double): Long =
    Math.floorDiv(Quantize.toFixed(world), Quantize.toFixed(1.0))

  /** One wound spire, as its lattice draws it before the ground is known. */
  private class Spire(val x: Double, val y: Double, val height: Double)

  private companion object {

    /**
     * Which feature kinds this materialiser turns into standing structures, and the map back to [SiteKind].
     *
     * One list rather than a filter and a `when` that have to agree. `BATTLEFIELD` is absent because it builds
     * nothing - it would be filtered in and then do nothing, which reads as an oversight either way round.
     */
    val SITE_KINDS = mapOf(
      FeatureKind.RUIN to SiteKind.RUIN,
      FeatureKind.ASH_RUIN to SiteKind.ASH_RUIN,
      FeatureKind.TOMB to SiteKind.TOMB,
      FeatureKind.MONUMENT to SiteKind.MONUMENT,
      FeatureKind.MINE to SiteKind.MINE,
      FeatureKind.MONASTERY to SiteKind.MONASTERY,
      FeatureKind.FORT to SiteKind.FORT,
      FeatureKind.LIGHTHOUSE to SiteKind.LIGHTHOUSE,
      FeatureKind.WOUND to SiteKind.WOUND,
      FeatureKind.SHRINE to SiteKind.SHRINE,
      FeatureKind.SANCTUARY to SiteKind.SANCTUARY,
      FeatureKind.SEAL to SiteKind.SEAL
    )

    fun kindOf(kind: FeatureKind): SiteKind? = SITE_KINDS[kind]

    /**
     * Metres of ash over the middle of a buried town.
     *
     * Pompeii's is four to six metres of it, which would be a hill rather than a mound at this radius; 2.2 is the
     * mound the tomb pass already established as reading well against a settlement footprint, and it leaves the
     * standing stubs visible rather than swallowing them.
     */
    const val ASH_DEPTH = 2.2

    // The three shrines. Every share is a fraction of `HistorySim.SHRINE_RADIUS` (18 m), so the ring is between
    // 11.7 m and 15.8 m out - a band about four metres thick with a clear interior, which is what makes a circle
    // read as a circle at a metre per voxel rather than as a low drum.
    const val SHRINE_RING_INNER = 0.65
    const val SHRINE_RING_OUTER = 0.88
    const val SHRINE_RING_HEIGHT = 2.6

    /** The ward stone: a single pillar, the tallest of the three so it carries across a frontier. */
    const val SHRINE_PILLAR_SHARE = 0.16
    const val SHRINE_PILLAR_HEIGHT = 5.4
    const val SHRINE_PLINTH_SHARE = 0.42
    const val SHRINE_PLINTH_HEIGHT = 0.6

    /** The cairn: a dome of rubble, wide and low, so it reads as piled rather than built. */
    const val SHRINE_CAIRN_SHARE = 0.55
    const val SHRINE_CAIRN_HEIGHT = 2.9

    const val SANCTUARY_IDOL_SHARE = 0.12
    const val SANCTUARY_IDOL_HEIGHT = 3.2
    const val SANCTUARY_FLOOR_SHARE = 0.7

    const val SEAL_PLINTH_SHARE = 0.2
    const val SEAL_PLINTH_HEIGHT = 1.0
    const val SEAL_RING_INNER = 0.75
    const val SEAL_RING_HEIGHT = 0.6
    const val SEAL_CRYSTAL_RADIUS = 0.5

    /** How much of the ash a fully decayed site has lost to weathering and slumping. */
    const val ASH_SETTLING = 0.35

    /** Inner share of the radius where nothing shows through the blanket at all. */
    const val ASH_BURIED_SHARE = 0.5

    /** Share of a ruin field's standing-wall chance that survives being buried. */
    const val ASH_STANDING_SHARE = 0.33

    /** A cloister, from the outside in: precinct wall, range of buildings, then the open garth. */
    const val MONASTERY_WALL_SHARE = 0.92
    const val MONASTERY_RANGE_SHARE = 0.55
    const val MONASTERY_WALL_HEIGHT = 3.4
    const val MONASTERY_RANGE_HEIGHT = 6.5

    /** Curtain wall, bailey, keep. */
    const val FORT_CURTAIN_SHARE = 0.88
    const val FORT_KEEP_SHARE = 0.34
    const val FORT_CURTAIN_HEIGHT = 6.0
    const val FORT_KEEP_HEIGHT = 12.0

    /** A tower on a base. Tall, because the whole purpose is being seen from a long way out. */
    const val LIGHTHOUSE_BASE_SHARE = 0.70
    const val LIGHTHOUSE_BASE_HEIGHT = 2.0
    const val LIGHTHOUSE_HEIGHT = 18.0

    /**
     * A wound: the crystal field's share of the radius, and the rampart that rings it.
     *
     * At the 260 m radius `HistorySim.WOUND_RADIUS` gives it, the field is 182 m across and the rampart is a
     * 78 m band. Deliberately the widest thing in this file: a player standing at the rim should not be able to
     * see the far side clearly, or it reads as a garden feature rather than as a hole in the world.
     */
    const val WOUND_RAMPART_SHARE = 0.70
    const val WOUND_RAMPART_HEIGHT = 3.4

    /**
     * The spire lattice: cell edge in metres, jitter as a share of it, and how often a cell holds one.
     *
     * Density is at the *centre* and tapers to nothing at the rampart, so the field has a middle. At 7 m cells
     * and 0.55 that is roughly 5 600 lattice cells over the field and something over a thousand spires in it -
     * dense enough to be a place, sparse enough to walk through.
     */
    const val WOUND_SPIRE_SPACING = 7.0
    const val WOUND_SPIRE_JITTER = 0.7
    const val WOUND_SPIRE_DENSITY = 0.55

    /** Metres. Tall enough to break the skyline from outside the rampart, which is the point of them. */
    const val WOUND_SPIRE_MIN_HEIGHT = 2.5
    const val WOUND_SPIRE_MAX_HEIGHT = 9.0

    /**
     * The lattice pitch in [Quantize] units.
     *
     * Fixed-point, and that is not an optimisation: the cell index has to be *exactly* the same integer for
     * every column in a cell, from either side of a chunk border, and `worldX / spacing` in doubles is not
     * required to be. `CrystalScatter` and `VegetationScatter` both index their lattices this way.
     */
    val WOUND_SPIRE_UNITS = Quantize.toFixed(WOUND_SPIRE_SPACING)

    /** Must match `Building.STOREY_HEIGHT`; the marker stores storeys, not metres. */
    const val STOREY_HEIGHT = 3.0

    /** Metres of wall thickness measured inwards from the footprint edge. */
    const val WALL_THICKNESS = 0.75

    const val SLAB_THICKNESS = 0.6
    const val ROOF_THICKNESS = 0.7

    /** Rise per metre of horizontal run. About forty degrees, which is what sheds snow and rain. */
    const val ROOF_PITCH = 0.85

    /**
     * Metres a ridge may stand above its eaves before the pitch is shallowed to hold it there.
     *
     * Does not bind on an ordinary house - a 10 m wide dwelling reaches 4.4 m and keeps a full pitch - and
     * bites only on the wide public buildings, which is where a fixed pitch produces a spire.
     */
    const val MAX_ROOF_RISE = 4.5

    /** A flat roof is not flat: it has a parapet, or it reads as an unfinished box. */
    const val PARAPET = 0.9

    const val DOOR_HEIGHT = 2.1
    const val DOOR_HALF_WIDTH = 0.7

    /** Metres of wall sunk below the base elevation, so a wall on uneven ground has no gap under it. */
    const val WALL_FOOTING = 1.2

    /** Metres of wall per merlon-and-crenel pair. */
    const val MERLON_PERIOD = 2.0
    const val CRENEL_DROP = 1.1

    /**
     * Widest half-thickness any wall may have.
     *
     * Used to expand the wall's own bounding box before the containment test, because a [MarkerFeature]
     * reports `corridorWidthMax` of zero - it is geometry, and geometry has no width. Without the expansion
     * a column half a metre outside the centerline's bbox is skipped and the wall has a notch in it at
     * every extremum.
     */
    const val MAX_WALL_HALF_THICKNESS = 4.0

    const val SCATTER_QUANTISE = 100.0

    /** Share of a fresh ruin's area covered in rubble at its centre. */
    const val RUBBLE_COVERAGE = 0.55

    /** How much of the rubble a fully decayed ruin has lost. Never all of it: earthworks outlast everything. */
    const val DECAY_THINNING = 0.7

    const val RUBBLE_HEIGHT = 0.7
    const val STANDING_CHANCE = 0.06
    const val STUB_HEIGHT = 3.2

    const val TOMB_HEIGHT = 2.8
    const val TOMB_DOORWAY_SHARE = 0.25

    const val MONUMENT_HEIGHT = 13.0
    const val MONUMENT_PLINTH = 1.1
    const val MONUMENT_SHAFT_SHARE = 0.3

    // A Shrine of Atonement. Shares are of the marker's radius (`AtonementShrineParams.radius`, 12 m).
    const val ATONEMENT_PLATFORM_HEIGHT = 0.5
    const val ATONEMENT_DAIS_SHARE = 0.2
    const val ATONEMENT_DAIS_HEIGHT = 0.4
    const val ATONEMENT_PILLAR_RING = 0.72
    const val ATONEMENT_PILLAR_SHARE = 0.09
    const val ATONEMENT_PILLAR_HEIGHT = 4.5
  }
}
