package net.bestia.zone.navigation.route

import net.bestia.zone.navigation.route.GroundRoute.Point
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class GroundRouteTest {

  private val bent = GroundRoute(listOf(Point(0, 0), Point(30, 0), Point(30, 40)))

  @Test
  fun `a place on the way is found past the bend, and held to the ends`() {
    assertEquals(70.0, bent.length)
    assertEquals(Point(15, 0), bent.at(15.0))
    assertEquals(Point(30, 0), bent.at(30.0))
    assertEquals(Point(30, 20), bent.at(50.0))
    assertEquals(Point(0, 0), bent.at(-5.0))
    assertEquals(Point(30, 40), bent.at(900.0))
  }

  @Test
  fun `a point walked over twice does not break the way`() {
    val still = GroundRoute(listOf(Point(5, 5), Point(5, 5), Point(5, 15)))

    assertEquals(Point(5, 10), still.at(5.0))
    assertEquals(Point(5, 5), GroundRoute(listOf(Point(5, 5))).at(3.0))
  }

  @Test
  fun `a way through a cave has heights, and keeps them when it is stored`() {
    val cave = GroundRoute(listOf(Point(0, 0, 10), Point(10, 0, 20), Point(20, 0)))

    assertEquals(Point(5, 0, 15), cave.at(5.0))
    assertEquals(null, cave.at(15.0).z, "outside it follows the ground")
    assertEquals(cave.points, GroundRoute.decode(cave.encode()).points)
  }

  @Test
  fun `a stored way reads back the same`() {
    assertEquals(bent.points, GroundRoute.decode(bent.encode()).points)
    assertEquals(listOf(Point(-3, 7)), GroundRoute.decode("-3,7").points)
  }
}
