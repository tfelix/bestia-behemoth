package net.bestia.loadtest.play

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerKindTest {

  @Test
  fun `every start town gets the same mix of players`() {
    val towns = 4
    val kindsByTown = (0 until 400).groupBy({ it % towns }, { PlayerKind.of(it, towns) })

    for (kinds in kindsByTown.values) {
      val shares = kinds.groupingBy { it }.eachCount()
      assertEquals(
        mapOf(PlayerKind.HUNTER to 50, PlayerKind.SHOPPER to 20, PlayerKind.TALKER to 20, PlayerKind.STROLLER to 10),
        shares
      )
    }
  }
}
