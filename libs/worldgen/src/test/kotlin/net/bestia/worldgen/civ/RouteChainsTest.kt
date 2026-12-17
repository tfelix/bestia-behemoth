package net.bestia.worldgen.civ

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RouteChainsTest {

  @Test
  fun `a route on its own is one way`() {
    val chains = RouteChains.of(listOf(intArrayOf(1, 2, 3, 4)))

    assertEquals(1, chains.size)
    assertArrayEquals(intArrayOf(1, 2, 3, 4), chains.single().cells)
  }

  @Test
  fun `a stretch two routes share is one way, and they part at its ends`() {
    val chains = RouteChains.of(listOf(intArrayOf(1, 2, 3, 4, 5), intArrayOf(10, 2, 3, 4, 11)))

    val shared = chains.single { it.routes == setOf(0, 1) }
    assertEquals(setOf(2, 3, 4), shared.cells.toSet())
    assertEquals(5, chains.size, "four arms and the stretch between the two junctions")
  }

  @Test
  fun `no stretch is laid twice`() {
    val routes = listOf(intArrayOf(1, 2, 3, 4, 5), intArrayOf(10, 2, 3, 4, 11), intArrayOf(5, 4, 3, 20))
    val steps = RouteChains.of(routes).flatMap { chain ->
      chain.cells.toList().zipWithNext { a, b -> minOf(a, b) to maxOf(a, b) }
    }

    assertEquals(steps.size, steps.toSet().size)
    assertEquals(setOf(1 to 2, 2 to 3, 3 to 4, 4 to 5, 2 to 10, 4 to 11, 3 to 20), steps.toSet())
  }
}
