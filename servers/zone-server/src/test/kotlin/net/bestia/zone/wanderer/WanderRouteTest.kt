package net.bestia.zone.wanderer

import net.bestia.zone.wanderer.WanderRoute.Point
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class WanderRouteTest {

  private val bent = WanderRoute(listOf(Point(0, 0), Point(30, 0), Point(30, 40)))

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
    val still = WanderRoute(listOf(Point(5, 5), Point(5, 5), Point(5, 15)))

    assertEquals(Point(5, 10), still.at(5.0))
    assertEquals(Point(5, 5), WanderRoute(listOf(Point(5, 5))).at(3.0))
  }

  @Test
  fun `a stored way reads back the same`() {
    assertEquals(bent.points, WanderRoute.decode(bent.encode()).points)
    assertEquals(listOf(Point(-3, 7)), WanderRoute.decode("-3,7").points)
  }
}
