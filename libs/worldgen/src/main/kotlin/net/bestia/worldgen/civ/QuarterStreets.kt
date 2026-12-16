package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs

/**
 * The streets of a town whose every street is the edge of a quarter.
 *
 * One system and no second one laid over it: a street that crossed a quarter's middle cost that quarter its plots
 * and left a sliver, a stub and a sharp corner where it met the quarter's own edge.
 *
 * A road through the town is the exception that has to be made to fit. `TownPatches` sets sites astride it so a
 * patch edge falls along it, but only *about* along it - the edge is straight and the road is not. So such an
 * edge is not drawn; the road's own line is, and every street that meets the road is brought onto that line.
 */
internal class QuarterStreets private constructor(
  val segments: List<StreetSegment>,
  private val roadEdges: Map<Long, Double>,
  private val bends: Map<Long, StreetBend>
) {

  /** The bend of the street along one patch edge, or null where it runs straight or is a road. */
  fun bendAlong(patch: Int, edge: Int): StreetBend? {
    return bends[keyOf(patch, edge)]
  }


  /**
   * How far the road strays from the patch edge that stands in for it, or null where the edge is no road.
   *
   * What a block along a road has to add to its setback: it is cut back from the straight edge, and the
   * carriageway is wherever the road really runs.
   */
  fun roadSagAlong(patch: Int, edge: Int): Double? {
    return roadEdges[keyOf(patch, edge)]
  }

  companion object {

    fun of(
      patches: List<TownPatch>,
      frame: TownFrame,
      segmentLength: Double,
      /** The patch kept open as the square, or -1. Its sides stay straight: its shape was chosen. */
      square: Int,
      roll: (Long, Long) -> Double,
      rankOf: (patch: Int, edge: Int) -> Int
    ): QuarterStreets {
      val segments = ArrayList<StreetSegment>()
      val roadEdges = HashMap<Long, Double>()
      val bends = HashMap<Long, StreetBend>()
      val junctions = frame.roads.map { ArrayList<Double>() }

      for ((index, patch) in patches.withIndex()) {
        val polygon = patch.polygon
        for (edge in polygon.indices) {
          // The town's edge is not a street: a ring road round the whole place is a thing no town grew.
          if (patch.edgeNeighbour[edge] < 0) continue

          val a = polygon[edge]
          val b = polygon[(edge + 1) % polygon.size]
          val onA = onARoad(frame.roads, a)
          val onB = onARoad(frame.roads, b)

          val along = roadAlong(frame.roads, a, b, onA, onB)
          if (along != null) {
            listOfNotNull(onA, onB).filter { it.road == along }.forEach { junctions[along].add(it.s) }
            roadEdges[keyOf(index, edge)] = sagOf(frame.roads[along], a, b)
            continue
          }

          onA?.let { junctions[it.road].add(it.s) }
          onB?.let { junctions[it.road].add(it.s) }

          val onSquare = index == square || patch.edgeNeighbour[edge] == square
          val bend = if (onSquare) null else StreetBend.of(a, b, roll)
          bend?.let { bends[keyOf(index, edge)] = it }

          // The ends stay where the junction is, on the road's line if it is one; only the middle bends.
          val line = (bend?.line(a) ?: listOf(a, b)).toMutableList()
          line[0] = onA?.point ?: a
          line[line.size - 1] = onB?.point ?: b
          for (i in 1 until line.size) {
            trimmed(frame, line[i - 1], line[i])?.let {
              segments.add(StreetSegment(it.first, it.second, rankOf(index, edge)))
            }
          }
        }
      }

      // Last road first: a road that shares its line with an earlier one hands that one its junctions.
      for (index in frame.roads.indices.reversed()) {
        segments.addAll(roadStreets(frame, index, junctions, segmentLength))
      }

      return QuarterStreets(segments, roadEdges, bends)
    }

    private class OnRoad(val road: Int, val s: Double, val point: Vec2d)

    private fun onARoad(roads: List<Polyline>, at: Vec2d): OnRoad? {
      var best: OnRoad? = null
      var nearest = ROAD_SNAP

      for ((index, road) in roads.withIndex()) {
        val projection = road.project(at)
        if (projection.distance >= nearest) continue
        nearest = projection.distance
        best = OnRoad(index, projection.s, projection.point)
      }

      return best?.let { sharedLine(roads, it) }
    }

    /**
     * [on], moved to the first road that runs along the same line there.
     *
     * Two roads often reach a town down one corridor, a few metres apart. Laid as two streets they are a doubled
     * high street whose halves join nothing, so the later road gives way wherever it runs beside an earlier one.
     */
    private fun sharedLine(roads: List<Polyline>, on: OnRoad): OnRoad {
      for (earlier in 0 until on.road) {
        val projection = roads[earlier].project(on.point)
        if (projection.distance < SAME_LINE) return OnRoad(earlier, projection.s, projection.point)
      }
      return on
    }

    /**
     * The road this patch edge stands in for, or null.
     *
     * Both ends on one road is the plain case. The other is an edge beside a road and parallel to it with an end
     * that missed the snap: drawn, it would be a second street a few metres from the first.
     */
    private fun roadAlong(roads: List<Polyline>, a: Vec2d, b: Vec2d, onA: OnRoad?, onB: OnRoad?): Int? {
      if (onA != null && onB != null && onA.road == onB.road) return onA.road

      val beside = onARoad(roads, a.lerp(b, 0.5)) ?: return null
      val heading = (b - a).normalized()
      val parallel = abs(heading dot roads[beside.road].tangentAt(beside.s)) > PARALLEL_COS
      return if (parallel) beside.road else null
    }

    private fun sagOf(road: Polyline, a: Vec2d, b: Vec2d): Double {
      return (0..SAG_SAMPLES).maxOf { road.project(a.lerp(b, it.toDouble() / SAG_SAMPLES)).distance }
    }

    /**
     * The road as street, cut at every junction a quarter street makes with it.
     *
     * Cut there rather than at even steps alone, so the junction is a shared end point. A street that merely
     * stopped on the road's line would touch it a hand's width off the chord and join nothing.
     */
    private fun roadStreets(
      frame: TownFrame,
      index: Int,
      junctions: List<MutableList<Double>>,
      segmentLength: Double
    ): List<StreetSegment> {
      val road = frame.roads[index]
      val own = junctions[index]
      val stations = ArrayList(own)
      var s = 0.0
      while (s < road.length) {
        if (own.none { abs(it - s) < MIN_ROAD_PIECE }) stations.add(s)
        s += segmentLength
      }
      stations.add(road.length)
      stations.sort()

      val out = ArrayList<StreetSegment>()
      var from = sharedLine(frame.roads, OnRoad(index, stations.first(), road.pointAt(stations.first())))
      for (i in 1 until stations.size) {
        if (stations[i] - stations[i - 1] < WELD) continue
        val to = sharedLine(frame.roads, OnRoad(index, stations[i], road.pointAt(stations[i])))
        val inTown = frame.encloses(from.point) && frame.encloses(to.point)
        // Both ends on another road's line: that road draws this stretch.
        val anothers = from.road != index && to.road != index
        if (inTown && !anothers) {
          out.add(StreetSegment(from.point, to.point, ROAD_RANK))
          if (from.road != index) junctions[from.road].add(from.s)
          if (to.road != index) junctions[to.road].add(to.s)
        }
        from = to
      }
      return out
    }

    /**
     * [a]-[b] cut back to ground a street can stand on, or null where neither end is on any.
     *
     * A patch on the town's edge reaches past it and a patch on the river ends in the water. A street dropped
     * whole for one such end leaves its blocks with no street between them, and no street comes down to the bank
     * for a bridge to start from.
     */
    private fun trimmed(frame: TownFrame, a: Vec2d, b: Vec2d): Pair<Vec2d, Vec2d>? {
      val insideA = stands(frame, a)
      val insideB = stands(frame, b)
      if (insideA && insideB) return a to b
      if (!insideA && !insideB) return null

      var inner = if (insideA) a else b
      var outer = if (insideA) b else a
      repeat(BOUNDARY_STEPS) {
        val middle = inner.lerp(outer, 0.5)
        if (stands(frame, middle)) inner = middle else outer = middle
      }

      return if (insideA) a to inner else inner to b
    }

    private fun stands(frame: TownFrame, at: Vec2d): Boolean {
      return frame.encloses(at) && frame.buildable(at)
    }

    private fun keyOf(patch: Int, edge: Int): Long {
      return patch.toLong() * MAX_EDGES + edge
    }

    /** A road is a high street whatever uses it: see `StreetTraffic.onTheRoads`. */
    private const val ROAD_RANK = 0

    /** Metres from a road within which a patch corner is taken to stand on it. */
    private const val ROAD_SNAP = 14.0

    /** Metres within which two roads are one line. Under the snap, so a corner on either is on the first. */
    private const val SAME_LINE = 10.0

    /** Cosine of the angle within which a patch edge runs along a road rather than across it: 25 degrees. */
    private const val PARALLEL_COS = 0.9

    /** No piece of road street shorter than this is cut only to keep the even step. Metres. */
    private const val MIN_ROAD_PIECE = 8.0

    private const val WELD = 0.05
    private const val SAG_SAMPLES = 4
    private const val BOUNDARY_STEPS = 12
    private const val MAX_EDGES = 64L
  }
}
