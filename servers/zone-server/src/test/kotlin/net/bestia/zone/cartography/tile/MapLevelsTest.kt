package net.bestia.zone.cartography.tile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MapLevelsTest {

  @Test
  fun `no configured level serves every level the world has`() {
    assertEquals(listOf(0, 1, 2, 3), MapLevels.of(emptyList(), topLevel = 3).served)
  }

  @Test
  fun `configured levels are served finest first, and no other`() {
    val levels = MapLevels.of(listOf(6, 0, 3, 3), topLevel = 7)

    assertEquals(listOf(0, 3, 6), levels.served)
    assertEquals(0, levels.finest)
    assertEquals(6, levels.coarsest)
    assertTrue(levels.serves(3))
    assertFalse(levels.serves(4))
  }

  @Test
  fun `a level the world is too small for is left out`() {
    assertEquals(listOf(0, 3), MapLevels.of(listOf(0, 3, 9), topLevel = 5).served)
  }

  @Test
  fun `a list with no level of this world is refused`() {
    assertThrows(IllegalArgumentException::class.java) { MapLevels.of(listOf(9, 12), topLevel = 5) }
  }
}
