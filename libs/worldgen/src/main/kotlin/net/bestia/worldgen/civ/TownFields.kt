package net.bestia.worldgen.civ

import net.bestia.worldgen.history.SiteChannels
import net.bestia.worldgen.vector.AreaFeature
import net.bestia.worldgen.vector.ConvexPolygons
import net.bestia.worldgen.vector.FeatureId
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Ring
import net.bestia.worldgen.vector.StationTable
import net.bestia.worldgen.vector.VectorFeature
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/** What a [FeatureKind.FIELD] carries. */
object FieldChannels {

  /** `SettlementChannels.INDEX` of the settlement that works this field. */
  const val SETTLEMENT = "settlement"

  /** Furrow direction, as its angle in radians. The one thing a field has that bare ground does not. */
  const val BEARING = "bearing"
}

/**
 * The worked ground around a settlement.
 *
 * A village is mostly its fields - they cover several times the ground the houses do, and from above they are
 * the largest thing about it. Without them a settlement is houses standing on undifferentiated grass, which
 * reads as a model of a village rather than a village.
 *
 * The ground is cut into plots of every size ([FieldQuilt]) and sown outwards from the one or two sides of the
 * town where it is level, dry and open ([FieldSides]). Tracks run between the plots and are joined to the lanes
 * and streets of the town, because a track is how the team got to the field.
 *
 * The fields were the cells of a Voronoi partition once, and then equal blocks in a ring. The first had no
 * shape anybody ploughed; the second was a chessboard with the town as its middle square.
 */
internal object TownFields {

  /** The fields of one settlement and the tracks between them. */
  class Laid(val fields: List<VectorFeature>, val tracks: List<Polyline>)

  /**
   * Fields for one settlement, or nothing where there is no room for any.
   *
   * @param built the settlement's own outline. Nothing is sown inside it.
   * @param reach how far out the fields go, in metres from the centre.
   */
  fun of(
    frame: TownFrame,
    built: Ring,
    reach: Double,
    /** Square metres of field to aim for. Less comes back where the ground refuses. */
    wanted: Double,
    /** Rivers, which a field stops short of. */
    channels: List<Polyline>,
    /** The settlement's houses, which a field stops short of by a yard. */
    buildings: List<Building>,
    /** The town's streets and the lanes out of it. A track that ends near one is joined to it. */
    streets: List<Polyline>,
    lanes: List<Polyline>,
    /** Country roads and trails, which run between fields rather than across them. */
    roads: List<Polyline>,
    /** Tombs and what else history raised by hand, which nobody ploughs. */
    sites: List<PointMarker>,
    /** Whether a point is out of the sea and every lake; see [Shoreline]. */
    dry: (Vec2d) -> Boolean,
    /** How much of the ground at a point is under trees, from 0 to 1. */
    canopy: (Vec2d) -> Double,
    settlement: Int,
    roll: (Long, Long) -> Double,
    nextId: () -> FeatureId
  ): Laid {
    if (wanted <= 0.0 || reach <= frame.builtRadius) return Laid(emptyList(), emptyList())

    val worth = { at: Vec2d -> if (dry(at)) openness(canopy(at)) * levelness(frame, at) else 0.0 }
    val key = Math.round(frame.centre.x) * 73_856_093L xor Math.round(frame.centre.y) * 19_349_663L
    val sides = FieldSides.of(frame, reach, worth, key, roll)
    if (sides.none) return Laid(emptyList(), emptyList())

    val keepOut = Obstacles(buildings, built.vertices, streets + lanes + roads, channels, sites)
    val quilt = FieldQuilt.around(frame.centre, reach, roll)

    val plots = quilt.plots
      .filter { !built.contains(it.centre) && it.centre.distanceTo(frame.centre) <= reach }
      // Each turn is taken once: a comparator would ask for the ground under a plot again at every comparison.
      .map { it to turnOf(it, sides, worth, roll) }
      .sortedWith(compareBy({ (_, turn) -> turn }, { (plot, _) -> plot.key }))
      .map { (plot, _) -> plot }

    val worked = ArrayList<FieldQuilt.Plot>()
    val sown = ArrayList<List<Vec2d>>()
    var area = 0.0
    for (plot in plots) {
      if (area >= wanted) break
      // Not every plot is worked. The gaps are the rough ground and the common between holdings.
      if (roll(plot.key, FALLOW_SALT) < FALLOW_SHARE) continue

      val outline = sownOn(plot, keepOut, frame, worth, dry, roll) ?: continue
      worked.add(plot)
      sown.add(outline)
      area += ConvexPolygons.area(outline)
    }

    // A field on its own, off among the trees, is nobody's: the plough goes where the neighbours' ploughs go.
    val together = inCompany(worked).toSet()
    val kept = worked.zip(sown).filter { (plot, _) -> plot in together }

    val between = quilt.tracksAmong(kept.map { it.first }).flatMap { outside(it, built) }
    val links = linksTo(streets + lanes, between, lanes, buildings, dry)

    // The links are laid after the fields were chosen, so the fields give way to them now.
    val aroundLinks = Obstacles(emptyList(), emptyList(), links, emptyList(), emptyList(), LINK_KEEP)
    val aroundTheLinks = kept.mapNotNull { (plot, sownOutline) ->
      val outline = ConvexPolygons.clean(aroundLinks.clip(sownOutline, middleOf(sownOutline)))
      if (worthSowing(outline)) plot to outline else null
    }
    // A link may have cost a group a field, and what is left of it may be too few.
    val stillTogether = inGroups(aroundTheLinks.map { it.first }).toSet()
    val fields = aroundTheLinks.filter { it.first in stillTogether }.mapNotNull { (plot, outline) ->

      val ring = runCatching { Ring(simplified(outline)) }.getOrNull() ?: return@mapNotNull null
      val furrow = furrowOf(plot, roll)
      AreaFeature(
        id = nextId(),
        kind = FeatureKind.FIELD,
        ring = ring,
        profile = null,
        perimeter = StationTable.Builder(ring.vertexCount, periodic = true)
          .channel(FieldChannels.SETTLEMENT) { settlement.toDouble() }
          .channel(FieldChannels.BEARING) { furrow }
          .build()
      )
    }

    return Laid(fields, between + links)
  }

  /**
   * The plots of [worked] that have company: in a group of fields, and held to it by more than one neighbour.
   *
   * A field that hangs on the rest by one side is the last one out and reads as a stray. Taking those away can
   * leave a group too small, so the groups are counted again after.
   */
  private fun inCompany(worked: List<FieldQuilt.Plot>): List<FieldQuilt.Plot> {
    val grouped = inGroups(worked)
    return inGroups(grouped.filter { plot -> grouped.count { plot.adjoins(it) } >= 2 })
  }

  /**
   * Whether what is left of a plot is a field: big enough, and wide enough to turn a plough on.
   *
   * What a road or the town's edge leaves of a plot is often a sliver along it. That is a verge.
   */
  private fun worthSowing(outline: List<Vec2d>): Boolean {
    if (outline.size < 3 || ConvexPolygons.area(outline) < MIN_AREA) return false
    val extent = ConvexPolygons.orientedExtent(outline) ?: return false
    return ConvexPolygons.area(outline) / (extent.halfAlong * 2.0) >= NARROWEST
  }

  /** The plots of [worked] that lie in a group of at least [FEWEST_TOGETHER] fields side by side. */
  private fun inGroups(worked: List<FieldQuilt.Plot>): List<FieldQuilt.Plot> {
    val group = IntArray(worked.size) { -1 }
    val sizes = ArrayList<Int>()

    for (start in worked.indices) {
      if (group[start] >= 0) continue

      val open = arrayListOf(start)
      group[start] = sizes.size
      var size = 0
      while (open.isNotEmpty()) {
        val at = open.removeAt(open.size - 1)
        size++
        for (other in worked.indices) {
          if (group[other] >= 0 || !worked[at].adjoins(worked[other])) continue
          group[other] = sizes.size
          open.add(other)
        }
      }
      sizes.add(size)
    }

    return worked.filterIndexed { index, _ -> sizes[group[index]] >= FEWEST_TOGETHER }
  }

  /**
   * When [plot] is taken, lowest first: the nearest on the chosen sides, and of two as near the better ground.
   *
   * Each a little out of its turn as well, so the far edge of the fields is ragged and not an arc.
   */
  private fun turnOf(plot: FieldQuilt.Plot, sides: FieldSides, worth: (Vec2d) -> Double, roll: (Long, Long) -> Double): Double {
    val poor = 1.0 + (1.0 - worth(plot.centre)) * POOR_LAST
    return sides.farness(plot.centre) * poor * (1.0 + roll(plot.key, RAGGED_SALT) * RAGGED)
  }

  /** What of [plot] is sown, cut back from what it must leave clear. Null where it is no ground for a field. */
  private fun sownOn(
    plot: FieldQuilt.Plot,
    keepOut: Obstacles,
    frame: TownFrame,
    worth: (Vec2d) -> Double,
    dry: (Vec2d) -> Boolean,
    roll: (Long, Long) -> Double
  ): List<Vec2d>? {
    val whole = plot.outline()
    // No corner in the water or on a bank, whatever the rest is like: that corner would not be ploughed.
    if ((whole + plot.centre).any { worth(it) <= 0.0 }) return null

    val outline = ConvexPolygons.clean(keepOut.clip(oddlyShaped(whole, plot.key, roll), plot.centre))
    if (!worthSowing(outline)) return null

    // Sown only on land, all of it: a strip half in a lake is not a half field, it is a shoreline. The outline is
    // walked every few metres, because a narrow inlet passes between corners. Slope is the buildable test's,
    // which may refuse a corner; water may not.
    if (!wholeOnLand(outline, dry)) return null
    if (outline.count { frame.buildable(it) } < outline.size - 1) return null

    return outline
  }

  /**
   * [rectangle], or now and then the same with one corner off.
   *
   * Not every field is square to its neighbours: a corner is lost to a pond, a spinney or an old boundary.
   */
  private fun oddlyShaped(rectangle: List<Vec2d>, key: Long, roll: (Long, Long) -> Double): List<Vec2d> {
    if (roll(key, ODD_SALT) >= ODD_SHARE) return rectangle

    val at = (roll(key, CORNER_SALT) * rectangle.size).toInt().coerceAtMost(rectangle.size - 1)
    val corner = rectangle[at]
    val onOneSide = corner.lerp(rectangle[(at + 1) % rectangle.size], CORNER_FROM + roll(key, CUT_ONE_SALT) * CORNER_SPAN)
    val onTheOther = corner.lerp(rectangle[(at + rectangle.size - 1) % rectangle.size], CORNER_FROM + roll(key, CUT_TWO_SALT) * CORNER_SPAN)

    val across = (onTheOther - onOneSide).normalized().perpendicular()
    val towardsCorner = if (((corner - onOneSide) dot across) > 0.0) across else across * -1.0
    return ConvexPolygons.clipByHalfPlane(rectangle, onOneSide, towardsCorner)
  }

  /**
   * The short ways that tie the tracks to the town: from a lane's end to the nearest track, and from a track's
   * end to the nearest street or lane.
   *
   * Without them a lane stops among the fields beside a track it never meets, and a track stops at the back
   * of the last gardens. Each is a path somebody walks every day, so it is there.
   */
  private fun linksTo(
    townWays: List<Polyline>,
    tracks: List<Polyline>,
    lanes: List<Polyline>,
    buildings: List<Building>,
    dry: (Vec2d) -> Boolean
  ): List<Polyline> {
    if (tracks.isEmpty()) return emptyList()
    val out = ArrayList<Polyline>()

    fun link(from: Vec2d, onto: List<Polyline>, most: Double) {
      val to = onto.map { it.project(from) }.minByOrNull { it.distance } ?: return
      if (to.distance < MET || to.distance > most) return

      val steps = (to.distance / LINK_STEP).toInt() + 1
      val clear = (0..steps).all { step ->
        val at = from.lerp(to.point, step.toDouble() / steps)
        dry(at) && buildings.none { it.centre.distanceTo(at) < max(it.halfLength, it.halfWidth) + LINK_STEP }
      }
      val crowded = out.any { other -> other.points.any { it.distanceTo(from) < LINKS_APART || it.distanceTo(to.point) < LINKS_APART } }
      if (clear && !crowded) out.add(Polyline(listOf(from, to.point)))
    }

    for (lane in lanes) {
      link(lane.points.last(), tracks, LANE_REACH)
    }
    for (track in tracks) {
      link(track.points.first(), townWays, TOWN_REACH)
      link(track.points.last(), townWays, TOWN_REACH)
    }

    return out
  }

  /** The stretches of [track] outside the settlement: inside it the streets are the ways. */
  private fun outside(track: Polyline, built: Ring): List<Polyline> {
    val out = ArrayList<Polyline>()
    var run = ArrayList<Vec2d>()
    val steps = max(1, (track.length / STEP).toInt())

    for (step in 0..steps) {
      val point = track.pointAt(track.length * step / steps)
      if (!built.contains(point)) {
        run.add(point)
        continue
      }
      if (run.size >= 2) out.add(Polyline(listOf(run.first(), run.last())))
      run = ArrayList()
    }
    if (run.size >= 2) out.add(Polyline(listOf(run.first(), run.last())))

    return out
  }

  /**
   * How little clearing ground under this much canopy needs: 1 with no trees, falling to a floor in closed wood.
   *
   * Never nothing. A village in the forest cleared its fields out of it, and the chunk tier fells the trees on
   * a field (`SettlementCover`). Wood is only the ground taken last.
   */
  private fun openness(canopy: Double): Double {
    return 1.0 - (canopy / CLOSED_WOOD).coerceIn(0.0, 1.0) * WOOD_COST
  }

  /** How level the ground at [at] is: 1 on the flat, 0 from [STEEPEST] on. */
  private fun levelness(frame: TownFrame, at: Vec2d): Double {
    val here = frame.groundAt(at)
    val east = frame.groundAt(Vec2d(at.x + SLOPE_STEP, at.y))
    val north = frame.groundAt(Vec2d(at.x, at.y + SLOPE_STEP))
    val slope = max(abs(east - here), abs(north - here)) / SLOPE_STEP
    return (1.0 - slope / STEEPEST).coerceIn(0.0, 1.0)
  }

  private fun middleOf(polygon: List<Vec2d>): Vec2d {
    return Vec2d(polygon.sumOf { it.x } / polygon.size, polygon.sumOf { it.y } / polygon.size)
  }

  /**
   * What a field must leave clear: the yards, the village edge, the ways and the tombs.
   *
   * A plot knows nothing of them, so without this a field ran over the last houses and a trail ploughed
   * straight through it. Each obstacle cuts the field by a straight line on the field's own side, which keeps
   * the field convex and so a field rather than a ragged remnant. Points as obstacles rather than shapes,
   * because a cut away from a point is one half-plane clip.
   */
  private class Obstacles(
    buildings: List<Building>,
    built: List<Vec2d>,
    ways: List<Polyline>,
    channels: List<Polyline>,
    sites: List<PointMarker>,
    wayKeep: Double = WAY_KEEP
  ) {

    private val points: List<Obstacle> = buildings.flatMap { building ->
      val along = building.bearing * building.halfLength
      val across = building.bearing.perpendicular() * building.halfWidth
      listOf(
        building.centre,
        building.centre + along + across,
        building.centre + along - across,
        building.centre - along + across,
        building.centre - along - across
      ).map { Obstacle(it, null, YARD) }
    } + samples(built + built.take(1)).map { Obstacle(it.first, null, EDGE_KEEP) } +
      ways.flatMap { way -> samples(way.points).map { Obstacle(it.first, it.second, wayKeep) } } +
      channels.flatMap { channel -> samples(channel.points).map { Obstacle(it.first, it.second, BANK_KEEP) } } +
      sites.map { Obstacle(it.position, null, it.attribute(SiteChannels.RADIUS) + SITE_KEEP) }

    /** [polygon] cut back from everything near it, or empty when [site] itself is on one of them. */
    fun clip(polygon: List<Vec2d>, site: Vec2d): List<Vec2d> {
      var field = polygon
      for (obstacle in points) {
        if (field.size < 3) return emptyList()
        val depth = ConvexPolygons.signedDistance(field, obstacle.at)
        if (depth <= -obstacle.keep) continue

        // Outside but too close, the field only gives way at its nearest edge. Cutting along a lane's own line
        // there would halve a field whose corner a lane merely ends beside.
        val away = if (depth < 0.0) {
          (obstacle.at - nearestOnEdge(field, obstacle.at)).normalized()
        } else {
          obstacle.awayFrom(site) ?: return emptyList()
        }
        field = ConvexPolygons.clipByHalfPlane(field, obstacle.at - away * obstacle.keep, away)
      }
      return field
    }

    private fun nearestOnEdge(polygon: List<Vec2d>, point: Vec2d): Vec2d {
      var nearest = polygon[0]
      var best = Double.MAX_VALUE
      for (i in polygon.indices) {
        val a = polygon[i]
        val ab = polygon[(i + 1) % polygon.size] - a
        val lengthSq = ab dot ab
        val t = if (lengthSq <= 0.0) 0.0 else (((point - a) dot ab) / lengthSq).coerceIn(0.0, 1.0)
        val candidate = a + ab * t
        val distance = candidate.distanceTo(point)
        if (distance < best) {
          best = distance
          nearest = candidate
        }
      }
      return nearest
    }

    /** Points every [STEP] metres along a chain of points, each with the direction the chain runs there. */
    private fun samples(chain: List<Vec2d>): List<Pair<Vec2d, Vec2d>> {
      val out = ArrayList<Pair<Vec2d, Vec2d>>()
      for (i in 0 until chain.size - 1) {
        val from = chain[i]
        val to = chain[i + 1]
        val length = from.distanceTo(to)
        if (length <= 0.0) continue

        val direction = (to - from) * (1.0 / length)
        val steps = (length / STEP).toInt() + 1
        for (step in 0 until steps) {
          out.add(from + direction * (length * step / steps) to direction)
        }
      }
      return out
    }
  }

  /**
   * One thing a field keeps [keep] metres from. A way cuts along its own [direction]; a house or the village edge
   * cuts square to the line from the field's site, as nothing else says which way the field should give.
   * Outside the field, any of them only trims the nearest edge; see [Obstacles.clip].
   */
  private class Obstacle(val at: Vec2d, val direction: Vec2d?, val keep: Double) {

    /** Unit normal pointing from the field's side to this obstacle, or null when [site] is on it. */
    fun awayFrom(site: Vec2d): Vec2d? {
      val offset = at - site
      if (direction == null) {
        if (offset.length <= keep) return null
        return offset.normalized()
      }

      val normal = direction.perpendicular()
      val side = offset dot normal
      if (abs(side) > keep) return if (side > 0.0) normal else normal * -1.0

      // The site is on the way's line but not on the way: a lane that ends pointing at the field. The field gives
      // way to the lane's end rather than to a road that is not there.
      if (offset.length <= keep) return null
      return offset.normalized()
    }
  }

  /** Whether every point along [outline], every [SHORE_STEP] metres, and its middle, are dry. */
  private fun wholeOnLand(outline: List<Vec2d>, dry: (Vec2d) -> Boolean): Boolean {
    for (i in outline.indices) {
      val from = outline[i]
      val to = outline[(i + 1) % outline.size]
      val steps = (from.distanceTo(to) / SHORE_STEP).toInt() + 1
      for (step in 0 until steps) {
        if (!dry(from.lerp(to, step.toDouble() / steps))) return false
      }
    }
    return dry(middleOf(outline))
  }

  /**
   * Which way a plot is ploughed: along its own length, a little off true.
   *
   * Along the length because that is how it was done - the fewer headlands a team has to turn on, the less
   * of the day is spent turning.
   */
  private fun furrowOf(plot: FieldQuilt.Plot, roll: (Long, Long) -> Double): Double {
    val axis = ConvexPolygons.orientedExtent(plot.outline())?.along ?: Vec2d(1.0, 0.0)
    val jitter = (roll(plot.key, FURROW_SALT) - 0.5) * 2.0 * FURROW_JITTER
    return atan2(axis.y, axis.x) + jitter
  }

  /** [Ring] is capped at its own vertex count, and a field has no detail worth spending them on. */
  private fun simplified(polygon: List<Vec2d>): List<Vec2d> {
    if (polygon.size <= MAX_VERTICES) return polygon
    val step = polygon.size.toDouble() / MAX_VERTICES
    return (0 until MAX_VERTICES).map { polygon[min(polygon.size - 1, (it * step).toInt())] }
  }

  /**
   * How many square metres of field a settlement of this many buildings works.
   *
   * From the buildings rather than from the area, so a settlement's fields grow with the mouths it has to
   * feed. Floored so the smallest hamlet still has ground to work, and capped because past a point a town
   * buys its bread rather than growing it.
   */
  fun areaFor(buildings: Int): Double {
    return (buildings * AREA_PER_BUILDING).coerceIn(LEAST_AREA, MOST_AREA)
  }

  /** How far the worked ground reaches, as a multiple of the built radius. */
  fun reachFor(builtRadius: Double): Double {
    return max(builtRadius * REACH_FACTOR, MIN_REACH)
  }

  /** How far apart the points are that a field's outline is tested for water at, in metres. */
  private const val SHORE_STEP = 10.0

  private const val REACH_FACTOR = 2.6
  private const val MIN_REACH = 320.0

  private const val AREA_PER_BUILDING = 1_600.0
  private const val LEAST_AREA = 30_000.0
  private const val MOST_AREA = 540_000.0

  /** How many fields must lie side by side for any of them to be kept. */
  private const val FEWEST_TOGETHER = 4

  /** The slope nobody ploughs, as rise over run, and the run it is measured over in metres. */
  private const val STEEPEST = 0.35
  private const val SLOPE_STEP = 30.0

  /** Canopy cover that is wood all through, and how much of its worth such ground loses. */
  private const val CLOSED_WOOD = 0.6
  private const val WOOD_COST = 0.8

  /** How much later the poorest ground is taken than the best at the same distance, as a share. */
  private const val POOR_LAST = 1.2

  /** Share of fields with a corner off, and where along its two sides the cut may fall. */
  private const val ODD_SHARE = 0.14
  private const val CORNER_FROM = 0.3
  private const val CORNER_SPAN = 0.4

  /** How far a lane's end may be from a track, and a track's end from the town's ways, to be joined. Metres. */
  private const val LANE_REACH = 160.0
  private const val TOWN_REACH = 160.0

  /** Metres between two links, at least: one way in serves the tracks near it. */
  private const val LINKS_APART = 160.0

  /** Metres a field keeps from a link's middle. A footpath's width, not a road's. */
  private const val LINK_KEEP = 5.0

  /** Metres under which two ways already meet. */
  private const val MET = 2.0
  private const val LINK_STEP = 6.0

  /** Metres from a house's corners that stay yard and garden. */
  private const val YARD = 17.0

  /** Metres a field keeps from the village edge, a way's middle and a river's. */
  private const val EDGE_KEEP = 9.0
  private const val WAY_KEEP = 11.0
  private const val BANK_KEEP = 14.0

  /** Metres of grass between a tomb's foot and the plough. */
  private const val SITE_KEEP = 3.0

  /** Metres between the points a way and the village edge are tested at. */
  private const val STEP = 8.0

  /** Square metres below which what is left of a strip is a verge rather than a field. */
  private const val MIN_AREA = 2_500.0

  /** Metres across below which what is left of a plot is a verge: its area over its length. */
  private const val NARROWEST = 28.0

  private const val MAX_VERTICES = 24

  /** How far a furrow may run off its field's own axis, in radians. About six degrees. */
  private const val FURROW_JITTER = 0.11

  /** Share of plots left unsown among the sown ones. */
  private const val FALLOW_SHARE = 0.1

  /** How far out of its turn a plot may be taken, as a share of its distance. */
  private const val RAGGED = 0.45

  private const val FURROW_SALT = 0x71L
  private const val FALLOW_SALT = 0x72L
  private const val RAGGED_SALT = 0x7BL
  private const val ODD_SALT = 0x7CL
  private const val CORNER_SALT = 0x7DL
  private const val CUT_ONE_SALT = 0x7EL
  private const val CUT_TWO_SALT = 0x7FL
}
