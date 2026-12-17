package net.bestia.worldgen.civ

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BuildingPrefabTest {

  @Test
  fun `a plain house is its whole box`() {
    val house = BuildingPrefab(1, "plain", RESIDENCE, 6, 10, 1, 2)

    assertEquals(60, house.floorArea)
    assertTrue(house.covers(5, 9))
  }

  @Test
  fun `an L stands on its wings and leaves the corner free`() {
    val house = BuildingPrefab(1, "l", RESIDENCE, 10, 10, 1, 2, listOf(PrefabWing(0, 0, 6, 10), PrefabWing(6, 4, 4, 6)))

    assertEquals(84, house.floorArea)
    assertTrue(house.covers(9, 9))
    assertFalse(house.covers(9, 0))
  }

  @Test
  fun `wings that overlap, stand apart or leave the door without a wall are refused`() {
    val overlapping = listOf(PrefabWing(0, 0, 6, 10), PrefabWing(4, 4, 6, 6))
    val apart = listOf(PrefabWing(0, 0, 4, 10), PrefabWing(6, 4, 4, 6))
    val doorless = listOf(PrefabWing(0, 0, 6, 10), PrefabWing(6, 4, 4, 6))

    assertThrows(IllegalArgumentException::class.java) { BuildingPrefab(1, "a", RESIDENCE, 10, 10, 1, 2, overlapping) }
    assertThrows(IllegalArgumentException::class.java) { BuildingPrefab(1, "b", RESIDENCE, 10, 10, 1, 2, apart) }
    assertThrows(IllegalArgumentException::class.java) { BuildingPrefab(1, "c", RESIDENCE, 10, 10, 1, 8, doorless) }
  }

  private companion object {
    val RESIDENCE = setOf(BuildingFunction.RESIDENCE)
  }
}
