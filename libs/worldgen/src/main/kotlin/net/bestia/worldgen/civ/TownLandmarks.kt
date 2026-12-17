package net.bestia.worldgen.civ

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The buildings a town cannot do without - its market hall, temples, halls and inns - each on a plot that holds it.
 *
 * Placed before anything else. Handing them the most valuable plots and hoping was not enough: a hall is larger
 * than most plots, and a plot that was too small, too steep or too near a road lost the town its hall. Each one
 * here takes the best plot it really stands on, and where no plot is large enough, two neighbours joined.
 */
internal object TownLandmarks {

  /** [building] stands on the plots [lots], which nothing else may be built on. */
  class Claim(val lots: List<Int>, val building: Building)

  /**
   * @param order the plots, most valuable first.
   * @param build the building of a function on a plot, or null where none fits. The index is the plot's own.
   * @param stands whether a building may stand where it is: level, dry and clear of roads and walls.
   */
  fun of(
    lots: List<Lot>,
    order: List<Int>,
    wanted: List<BuildingFunction>,
    build: (Lot, BuildingFunction, Int) -> Building?,
    stands: (Building) -> Boolean
  ): List<Claim> {
    val claims = ArrayList<Claim>()
    val taken = HashSet<Int>()

    // A dwelling prefab stands in for a trade that has none to fit. Not here: an inn in a cottage is no inn.
    fun proper(lot: Lot, function: BuildingFunction, index: Int): Building? {
      val building = build(lot, function, index) ?: return null
      val ofItsKind = building.prefab?.prefab?.functions?.contains(function) == true
      val free = claims.none { it.building.overlaps(building) }

      return building.takeIf { ofItsKind && free && stands(it) }
    }

    for (function in wanted) {
      val free = order.filterNot { it in taken }
      val claim = onOnePlot(lots, free, function, ::proper) ?: onTwoPlots(lots, free, function, ::proper) ?: continue
      claims.add(claim)
      taken.addAll(claim.lots)
    }

    return claims
  }

  private fun onOnePlot(
    lots: List<Lot>,
    free: List<Int>,
    function: BuildingFunction,
    build: (Lot, BuildingFunction, Int) -> Building?
  ): Claim? {
    for (index in free) {
      val building = build(lots[index], function, index) ?: continue
      return Claim(listOf(index), building)
    }
    return null
  }

  private fun onTwoPlots(
    lots: List<Lot>,
    free: List<Int>,
    function: BuildingFunction,
    build: (Lot, BuildingFunction, Int) -> Building?
  ): Claim? {
    for (index in free) {
      for (other in free) {
        if (other == index) continue
        val joined = joined(lots[index], lots[other]) ?: continue
        val building = build(joined, function, index) ?: continue
        return Claim(listOf(index, other), building)
      }
    }
    return null
  }

  /** The two plots as one, or null where they are not neighbours on one side of one street. */
  private fun joined(a: Lot, b: Lot): Lot? {
    if ((a.inwards dot b.inwards) < SAME_SIDE) return null

    val along = a.inwards.perpendicular()
    val apart = b.centre - a.centre
    val aside = apart dot along
    val behind = apart dot a.inwards
    if (abs(behind) > MOST_STEP || abs(aside) > a.halfFrontage + b.halfFrontage + WIDEST_GAP) return null

    val from = min(-a.halfFrontage, aside - b.halfFrontage)
    val to = max(a.halfFrontage, aside + b.halfFrontage)

    return Lot(
      centre = a.centre + along * ((from + to) * 0.5) + a.inwards * (behind * 0.5),
      inwards = a.inwards,
      halfFrontage = (to - from) * 0.5,
      // The shallower of the two: behind the deeper one's neighbour is somebody else's yard.
      halfDepth = min(a.halfDepth, b.halfDepth),
      streetRank = min(a.streetRank, b.streetRank),
      fromMarket = a.fromMarket
    )
  }

  /** Cosine between the two plots' facings: under ten degrees apart, they stand on one straight row. */
  private const val SAME_SIDE = 0.985

  /** Metres one plot may stand behind its neighbour, and the widest gap between two that are neighbours. */
  private const val MOST_STEP = 3.0
  private const val WIDEST_GAP = 4.0
}
