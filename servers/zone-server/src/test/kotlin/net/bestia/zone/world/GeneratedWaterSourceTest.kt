package net.bestia.zone.world

import net.bestia.worldgen.vector.Aabb
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.region.RegionGrid
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The water grid over the dev world, at its largest lake. A map click across a lake once walked straight into it.
 *
 * ```
 *        ~~~~~~~     x  <- the player stands here
 *   ~~~~~~~~~~~~~~~~~~~~~~
 *   ~~~~~~~~~ lake ~~~~~~~
 *   ~~~~~~~~~~~~~~~~~~~~~~
 *   ~~~~~~~~~~~~~    o  <- and clicks here, across its eastern arm
 *   ~~~~~~~~~~~~~
 * ```
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GeneratedWaterSourceTest {

  // One grid for the class: it caches what it has surveyed, and the dev world is the same in every test.
  private val water = GeneratedWaterSource.of(GeneratedWorlds.dev())
  private val grid = RegionGrid(water)

  @Test
  fun `the lake is water and its shores are not`() {
    assertTrue(grid.isWaterAt(IN_THE_LAKE))
    assertFalse(grid.isWaterAt(STOOD))
    assertFalse(grid.isWaterAt(CLICKED))
  }

  @Test
  fun `a click across the lake is walked round it`() {
    val way = assertIs<RegionGrid.Way.Found>(grid.wayBetween(STOOD, CLICKED))

    assertEquals(CLICKED, way.points.last())
    assertTrue(way.points.size > 1, "it went straight across")
    (listOf(STOOD) + way.points).zipWithNext().forEach { (a, b) -> assertMostlyDry(a, b) }
  }

  @Test
  fun `a way down a river valley keeps to the valley`() {
    // The course over the macro graph once walked 30 km between these two, east over the mountains and back.
    val way = assertIs<RegionGrid.Way.Found>(RegionGrid(water).wayBetween(UP_THE_VALLEY, DOWN_THE_VALLEY))
    val points = listOf(UP_THE_VALLEY) + way.points

    val walked = points.zipWithNext { a, b -> Math.hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) }.sum()
    val straight = Math.hypot(
      (DOWN_THE_VALLEY.x - UP_THE_VALLEY.x).toDouble(), (DOWN_THE_VALLEY.y - UP_THE_VALLEY.y).toDouble(),
    )
    assertTrue(walked < straight * 1.2, "it walked ${walked.toInt()} m for ${straight.toInt()}: ${way.points}")
    assertTrue(points.all { it.x in 44_000..47_500 }, "it left the valley: ${way.points}")
  }

  /**
   * At most half a cell of water along a stretch, shallows included: a way may clip a shore or ford a stream, but
   * neither swims the lake nor wades its margin. It once waded 167 m of it, the shallows being free going.
   */
  private fun assertMostlyDry(a: Vec3L, b: Vec3L) {
    val survey = water.survey(Aabb(
      minOf(a.x, b.x) - 1.0, minOf(a.y, b.y) - 1.0, maxOf(a.x, b.x) + 1.0, maxOf(a.y, b.y) + 1.0,
    ), exact = true)
    val length = Math.hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toInt()

    var wetRun = 0
    for (i in 0..length) {
      val t = if (length == 0) 0.0 else i.toDouble() / length
      val x = a.x + (b.x - a.x) * t
      val y = a.y + (b.y - a.y) * t
      wetRun = if (survey.isWet(x, y)) wetRun + 1 else 0
      if (wetRun > MAX_WET_RUN_METRES) fail("$a -> $b runs through ${wetRun} m of water at ($x, $y)")
    }
  }

  private companion object {
    val STOOD = Vec3L(58600, 47600, 0)
    val IN_THE_LAKE = Vec3L(58600, 46850, 0)
    val CLICKED = Vec3L(58600, 46200, 0)

    val UP_THE_VALLEY = Vec3L(45071, 34065, 0)
    val DOWN_THE_VALLEY = Vec3L(46220, 25810, 0)

    const val MAX_WET_RUN_METRES = 16
  }
}
