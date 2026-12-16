package net.bestia.worldgen.place

import net.bestia.worldgen.core.BaseHeightField
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.World
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The world's named mountain tops and hills.
 *
 * Derived from a finished world like [PlaceRegions], not a stage: nothing in the world tier or the chunk tier
 * depends on a summit, so it needs no version and no storage, and a consumer builds it when it wants names.
 *
 * ### Found coarse, placed fine
 *
 * A candidate is a kilometre cell higher than its eight neighbours, which is cheap over a whole world and
 * finds every top a kilometre or more across. Its position is then searched on [BaseHeightField], because the
 * raster's maximum is a cell centre and the real top can stand half a kilometre from it - a peak label beside
 * its own summit reads as a mistake on any map with contours.
 */
class Summits private constructor(val all: List<Summit>) {

  fun within(area: Aabb): List<Summit> {
    return all.filter { area.contains(it.position.x, it.position.y) }
  }

  /** A top before it is named: where it is, how it stands, and the raster cell it was found in. */
  internal class Top(
    val cellX: Int,
    val cellY: Int,
    val position: Vec2d,
    val height: Double,
    val relief: Double,
    val kind: SummitKind
  )

  companion object {

    /** Coarse search step and reach around a cell centre, then the fine step and reach around its best. */
    private const val COARSE_STEP_METRES = 100.0
    private const val COARSE_REACH_SHARE = 0.7
    private const val FINE_STEP_METRES = 20.0
    private const val FINE_REACH_METRES = 120.0
    private const val MAX_CLIMBS = 8

    /** Relief is measured against the lowest of these rings round a top. */
    private val RELIEF_RINGS_METRES = doubleArrayOf(1000.0, 2000.0)
    private const val RELIEF_DIRECTIONS = 16

    /** Two named tops closer than this are one massif, and only the higher keeps a name. */
    private const val MIN_SPACING_METRES = 1500.0

    fun of(world: World, base: BaseHeightField): Summits {
      val tops = spaced(findTops(world, base))
      return Summits(SummitNaming.nameAll(world, tops))
    }

    private fun findTops(world: World, base: BaseHeightField): List<Top> {
      val elevation = world.layers.require<FloatLayer>(LayerId.ELEVATION)
      val region = elevation.region
      val metres = region.resolution.metresPerCell
      val seaLevel = world.config.seaLevel
      val tops = ArrayList<Top>()

      for (y in region.minY..region.maxY) {
        for (x in region.minX..region.maxX) {
          if (elevation[x, y] <= seaLevel) continue
          if (!isHighestAround(elevation, x, y)) continue

          val position = highestNear(base, (x + 0.5) * metres, (y + 0.5) * metres, metres * COARSE_REACH_SHARE)
          val height = base.heightAt(position.x, position.y)
          val relief = height - lowestAround(base, position, seaLevel)
          val kind = SummitKind.of(relief) ?: continue

          tops += Top(x, y, position, height, relief, kind)
        }
      }
      return tops
    }

    /** Strictly higher than every neighbour, with ties going to the lower index so a plateau yields one top. */
    private fun isHighestAround(elevation: FloatLayer, x: Int, y: Int): Boolean {
      val e = elevation[x, y]
      for (dy in -1..1) {
        for (dx in -1..1) {
          if (dx == 0 && dy == 0) continue
          val n = elevation[x + dx, y + dy]
          if (n > e) return false
          if (n == e && (dy < 0 || (dy == 0 && dx < 0))) return false
        }
      }
      return true
    }

    /** The coarse best, then a fine search re-centred until it stops moving: a top can lie past one window. */
    private fun highestNear(base: BaseHeightField, cx: Double, cy: Double, reach: Double): Vec2d {
      var best = highestOnGrid(base, cx, cy, reach, COARSE_STEP_METRES)
      repeat(MAX_CLIMBS) {
        val next = highestOnGrid(base, best.x, best.y, FINE_REACH_METRES, FINE_STEP_METRES)
        if (next == best) return best
        best = next
      }
      return best
    }

    private fun highestOnGrid(base: BaseHeightField, cx: Double, cy: Double, reach: Double, step: Double): Vec2d {
      var best = Vec2d(cx, cy)
      var bestHeight = base.heightAt(cx, cy)
      val steps = (reach / step).toInt()
      for (j in -steps..steps) {
        for (i in -steps..steps) {
          val x = cx + i * step
          val y = cy + j * step
          val h = base.heightAt(x, y)
          if (h > bestHeight) {
            bestHeight = h
            best = Vec2d(x, y)
          }
        }
      }
      return best
    }

    /** The sea surface counts as the floor, or every islet would rise from the seabed and be a mountain. */
    private fun lowestAround(base: BaseHeightField, top: Vec2d, seaLevel: Double): Double {
      var lowest = Double.MAX_VALUE
      for (radius in RELIEF_RINGS_METRES) {
        for (k in 0 until RELIEF_DIRECTIONS) {
          val angle = 2 * PI * k / RELIEF_DIRECTIONS
          val h = base.heightAt(top.x + cos(angle) * radius, top.y + sin(angle) * radius)
          lowest = minOf(lowest, maxOf(h, seaLevel))
        }
      }
      return lowest
    }

    private fun spaced(tops: List<Top>): List<Top> {
      val kept = ArrayList<Top>()
      for (top in tops.sortedByDescending { it.height }) {
        if (kept.none { it.position.distanceTo(top.position) < MIN_SPACING_METRES }) kept += top
      }
      // Back into raster order, so naming - which re-rolls against names already given - does not depend on
      // the heights' tie-breaks.
      return kept.sortedWith(compareBy({ it.cellY }, { it.cellX }))
    }
  }
}
