package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.AreaFeature
import net.bestia.worldgen.vector.ConvexPolygons
import net.bestia.worldgen.vector.FeatureId
import net.bestia.worldgen.vector.FeatureKind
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
 * Laid out in blocks on the world's own grid, each block cut into a few strips. A strip is what one team
 * ploughs: long, narrow and straight, because a plough turns badly. A track runs round every block, which is
 * how the team got there, so the tracks make the lanes of the open country and lead back to the town.
 *
 * The fields used to be the cells of a Voronoi partition. Those came out large, many-sided and at every
 * bearing, which is the shape of a partition and of no field anybody ploughed.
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
    /** How many blocks' worth of fields to aim for. Fewer come back where the ground refuses. */
    wanted: Int,
    /** Rivers, which a field stops short of. */
    channels: List<Polyline>,
    /** The settlement's houses, which a field stops short of by a yard. */
    buildings: List<Building>,
    /** Streets, roads and trails, which run between fields rather than across them. */
    ways: List<Polyline>,
    /** Whether a point is out of the sea and every lake; see [Shoreline]. */
    dry: (Vec2d) -> Boolean,
    settlement: Int,
    roll: (Long, Long) -> Double,
    nextId: () -> FeatureId
  ): Laid {
    if (wanted < 1 || reach <= frame.builtRadius) return Laid(emptyList(), emptyList())

    val keepOut = Obstacles(buildings, built, ways, channels)
    val fields = ArrayList<VectorFeature>()
    val worked = ArrayList<FieldBlock>()

    // Nearest first: a settlement works what is close to it, and the count runs out before the reach does.
    val blocks = FieldBlock.around(frame.centre, reach)
      .filter { !built.contains(it.centre) }
      .sortedWith(compareBy<FieldBlock> { it.centre.distanceSquaredTo(frame.centre) }.thenBy { it.key })

    for (block in blocks) {
      if (worked.size >= wanted) break

      // Not every block is worked, and the further out the less of it is. The gaps are the rough ground, the
      // wood and the common between holdings.
      val away = block.centre.distanceTo(frame.centre)
      val share = ((away - frame.builtRadius) / (reach - frame.builtRadius)).coerceIn(0.0, 1.0)
      if (roll(block.key, FALLOW_SALT) > NEAR_KEEP + (FAR_KEEP - NEAR_KEEP) * share) continue

      val sown = block.strips(roll).mapNotNull { strip -> fieldOn(strip, keepOut, frame, dry, settlement, block.key, roll, nextId) }
      if (sown.isEmpty()) continue

      fields.addAll(sown)
      worked.add(block)
    }

    return Laid(fields, FieldBlock.tracksBetween(worked).flatMap { outside(it, built) })
  }

  /** The field on one strip of a block, cut back from what it must leave clear. Null where too little is left. */
  private fun fieldOn(
    strip: List<Vec2d>,
    keepOut: Obstacles,
    frame: TownFrame,
    dry: (Vec2d) -> Boolean,
    settlement: Int,
    blockKey: Long,
    roll: (Long, Long) -> Double,
    nextId: () -> FeatureId
  ): VectorFeature? {
    val site = Vec2d(strip.sumOf { it.x } / strip.size, strip.sumOf { it.y } / strip.size)
    val polygon = ConvexPolygons.clean(keepOut.clip(strip, site))
    if (polygon.size < 3 || ConvexPolygons.area(polygon) < MIN_AREA) return null

    val ring = runCatching { Ring(simplified(polygon)) }.getOrNull() ?: return null
    // Sown only on land, all of it: a strip half in a lake is not a half field, it is a shoreline. The outline is
    // walked every few metres, because a narrow inlet passes between corners. Slope is the buildable test's,
    // which may refuse a corner; water may not.
    if (!wholeOnLand(ring, dry)) return null
    if (ring.vertices.count { frame.buildable(it) } < ring.vertexCount - 1) return null

    return AreaFeature(
      id = nextId(),
      kind = FeatureKind.FIELD,
      ring = ring,
      profile = null,
      perimeter = StationTable.Builder(ring.vertexCount, periodic = true)
        .channel(FieldChannels.SETTLEMENT) { settlement.toDouble() }
        // By the block and not the strip: the strips of a block were ploughed by one holding, one way.
        .channel(FieldChannels.BEARING) { furrowOf(strip, blockKey, roll) }
        .build()
    )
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
   * What a field must leave clear: the yards, the village edge and the ways.
   *
   * A Voronoi cell knows nothing of them, so without this a field ran over the last houses and a trail ploughed
   * straight through it. Each obstacle cuts the field by a straight line on the field's own side, which keeps
   * the field convex and so a field rather than a ragged remnant. Points as obstacles rather than shapes,
   * because a cut away from a point is one half-plane clip.
   */
  private class Obstacles(buildings: List<Building>, built: Ring, ways: List<Polyline>, channels: List<Polyline>) {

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
    } + samples(built.vertices + built.vertices.first()).map { Obstacle(it.first, null, EDGE_KEEP) } +
      ways.flatMap { way -> samples(way.points).map { Obstacle(it.first, it.second, WAY_KEEP) } } +
      channels.flatMap { channel -> samples(channel.points).map { Obstacle(it.first, it.second, BANK_KEEP) } }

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

  /** Whether every point along [ring], every [SHORE_STEP] metres, and its middle, are dry. */
  private fun wholeOnLand(ring: Ring, dry: (Vec2d) -> Boolean): Boolean {
    val corners = ring.vertices
    for (i in corners.indices) {
      val from = corners[i]
      val to = corners[(i + 1) % corners.size]
      val steps = (from.distanceTo(to) / SHORE_STEP).toInt() + 1
      for (step in 0 until steps) {
        val t = step.toDouble() / steps
        if (!dry(Vec2d(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t))) return false
      }
    }
    val middle = Vec2d(corners.sumOf { it.x } / corners.size, corners.sumOf { it.y } / corners.size)
    return dry(middle)
  }

  /**
   * Which way a strip is ploughed: along its own length, a little off true.
   *
   * Along the length because that is how it was done - the fewer headlands a team has to turn on, the less
   * of the day is spent turning.
   */
  private fun furrowOf(strip: List<Vec2d>, blockKey: Long, roll: (Long, Long) -> Double): Double {
    val axis = ConvexPolygons.orientedExtent(strip)?.along ?: Vec2d(1.0, 0.0)
    val jitter = (roll(blockKey, FURROW_SALT) - 0.5) * 2.0 * FURROW_JITTER
    return atan2(axis.y, axis.x) + jitter
  }

  /** [Ring] is capped at its own vertex count, and a field has no detail worth spending them on. */
  private fun simplified(polygon: List<Vec2d>): List<Vec2d> {
    if (polygon.size <= MAX_VERTICES) return polygon
    val step = polygon.size.toDouble() / MAX_VERTICES
    return (0 until MAX_VERTICES).map { polygon[min(polygon.size - 1, (it * step).toInt())] }
  }

  /**
   * How many blocks of fields a settlement of this many buildings works.
   *
   * From the buildings rather than from the area, so a settlement's fields grow with the mouths it has to
   * feed. Floored so the smallest hamlet still has ground to work, and capped because past a point a town
   * buys its bread rather than growing it.
   */
  fun countFor(buildings: Int): Int {
    return (buildings / BUILDINGS_PER_BLOCK).coerceIn(MIN_BLOCKS, MAX_BLOCKS)
  }

  /** How far the worked ground reaches, as a multiple of the built radius. */
  fun reachFor(builtRadius: Double): Double {
    return max(builtRadius * REACH_FACTOR, MIN_REACH)
  }

  /** How far apart the points are that a field's outline is tested for water at, in metres. */
  private const val SHORE_STEP = 10.0

  private const val REACH_FACTOR = 2.6
  private const val MIN_REACH = 260.0

  private const val BUILDINGS_PER_BLOCK = 3
  private const val MIN_BLOCKS = 4
  private const val MAX_BLOCKS = 110

  /** Metres from a house's corners that stay yard and garden. */
  private const val YARD = 17.0

  /** Metres a field keeps from the village edge, a way's middle and a river's. */
  private const val EDGE_KEEP = 9.0
  private const val WAY_KEEP = 11.0
  private const val BANK_KEEP = 14.0

  /** Metres between the points a way and the village edge are tested at. */
  private const val STEP = 8.0

  /** Square metres below which what is left of a strip is a verge rather than a field. */
  private const val MIN_AREA = 700.0

  private const val MAX_VERTICES = 24

  /** How far a furrow may run off its field's own axis, in radians. About six degrees. */
  private const val FURROW_JITTER = 0.11

  /**
   * How much of the ground is actually worked, beside the town and at the far edge of its reach.
   *
   * The fall-off is the point: a settlement works what is close to it hardest, and the last fields out are
   * islands in whatever the country was doing anyway.
   */
  private const val NEAR_KEEP = 0.95
  private const val FAR_KEEP = 0.4

  private const val FURROW_SALT = 0x71L
  private const val FALLOW_SALT = 0x72L
}
