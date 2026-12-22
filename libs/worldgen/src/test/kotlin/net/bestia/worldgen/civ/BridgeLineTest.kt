package net.bestia.worldgen.civ

import kotlin.math.abs
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BridgeLineTest {

  @Test
  fun `a deck lies square to a river that runs along the grid, whatever the road does`() {
    val river = direction(95.0)

    assertEquals(1.0, BridgeLine.acrossFor(river, direction(60.0), DIAGONAL).x)
    assertEquals(-1.0, BridgeLine.acrossFor(river, direction(170.0), DIAGONAL).x)
  }

  @Test
  fun `a deck over a diagonal river never lies across its own road`() {
    for (riverDegrees in listOf(40.0, 44.0, 46.0, 50.0, 130.0, 137.0)) {
      // A road that all but runs along the river may be turned by as much as the river is off the diagonal, too.
      val turn = 45.0 + abs(riverDegrees % 90.0 - 45.0)
      for (roadDegrees in 0 until 360 step 7) {
        val road = direction(roadDegrees.toDouble())
        val deck = BridgeLine.acrossFor(direction(riverDegrees), road, DIAGONAL)

        assertTrue(
          (deck dot road) >= cos(Math.toRadians(turn)) - 1e-9,
          "a road at $roadDegrees over a river at $riverDegrees got the deck $deck"
        )
      }
    }
  }

  @Test
  fun `a deck leads to the bank its road crosses to`() {
    for (riverDegrees in 0 until 360 step 5) {
      val river = direction(riverDegrees + 1.0)
      for (roadDegrees in 0 until 360 step 7) {
        val road = direction(roadDegrees.toDouble())
        val left = river.perpendicular()
        if (abs(road dot left) < 1e-6) continue

        val deck = BridgeLine.acrossFor(river, road, DIAGONAL)

        assertTrue((deck dot left) * (road dot left) > 0.0, "a road at $roadDegrees over a river at $riverDegrees got the deck $deck")
      }
    }
  }

  private fun direction(degrees: Double): Vec2d {
    return Vec2d(cos(Math.toRadians(degrees)), sin(Math.toRadians(degrees)))
  }

  private companion object {
    val DIAGONAL = SettlementParams().bridgeDiagonal
  }
}
