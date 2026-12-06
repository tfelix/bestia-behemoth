package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Vec2d
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlacedPrefabTest {

  private val house = BuildingPrefabs.of(2)

  @Test
  fun `a prefab turns to the world axis nearest the plot's own and lands on whole metres near its centre`() {
    for (degrees in listOf(0.0, 30.0, 44.0, 46.0, 100.0, 181.0, 260.0, 359.0)) {
      val radians = Math.toRadians(degrees)
      val inwards = Vec2d(cos(radians), sin(radians))
      val wanted = Vec2d(103.37, -48.81)

      val placed = PlacedPrefab.near(house, wanted, inwards)

      assertTrue(placed.inwards dot inwards >= cos(Math.toRadians(45.0)) - 1e-9, "$degrees")
      assertTrue(abs(placed.centre.x - wanted.x) <= 0.5 && abs(placed.centre.y - wanted.y) <= 0.5, "$degrees")
    }
  }

  @Test
  fun `the footprint covers exactly the cells the prefab's own grid turns into`() {
    for (turns in 0..3) {
      val placed = PlacedPrefab(house, turns, 10, 20)
      val cells = (0 until house.width).flatMap { x ->
        (0 until house.depth).map { y ->
          val turned = PlacedPrefab.turned(x.toDouble(), y.toDouble(), turns)
          Vec2d(10 + turned.x + 0.5, 20 + turned.y + 0.5)
        }
      }

      assertEquals(cells.sumOf { it.x } / cells.size, placed.centre.x, 1e-9)
      assertEquals(cells.sumOf { it.y } / cells.size, placed.centre.y, 1e-9)
    }
  }

  @Test
  fun `a plot turned off the grid holds less than a square one`() {
    val square = Vec2d(0.0, 1.0)
    val diagonal = Vec2d(cos(Math.toRadians(45.0)), sin(Math.toRadians(45.0)))

    assertTrue(PlacedPrefab.fits(house, square, 4.0, 6.0))
    assertFalse(PlacedPrefab.fits(house, diagonal, 4.0, 6.0))
  }
}
