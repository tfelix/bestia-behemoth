package net.bestia.loadtest

import net.bestia.loadtest.play.Tiles
import kotlin.test.Test
import kotlin.test.assertEquals

class WalkOrderTest {

  @Test
  fun `only the goal is a waypoint and the steps travel as differences`() {
    val steps = listOf(Tiles.at(5, 5, 1), Tiles.at(6, 6, 1), Tiles.at(6, 7, 1))

    val order = WalkOrder.of(entityId = 7, steps)

    // The zone reads each waypoint as a stop of a journey and refuses more than a few of them.
    assertEquals(listOf(Tiles.at(6, 7, 1)), order.waypointsList)
    assertEquals(Tiles.at(5, 5, 1), order.firstLeg.first)
    assertEquals(listOf(1, 1, 0, 0, 1, 0), order.firstLeg.deltasList)
  }
}
