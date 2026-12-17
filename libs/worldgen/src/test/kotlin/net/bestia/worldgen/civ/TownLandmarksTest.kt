package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Vec2d
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TownLandmarksTest {

  @Test
  fun `a landmark takes the best plot it stands on, not the best plot`() {
    val lots = listOf(plot(0.0), plot(20.0), plot(40.0))

    val claims = TownLandmarks.of(lots, listOf(0, 1, 2), listOf(BuildingFunction.INN), ::innOn) { it.centre.x > 10.0 }

    assertEquals(listOf(listOf(1)), claims.map { it.lots })
  }

  @Test
  fun `two neighbours are joined where no plot alone holds the building`() {
    val narrow = listOf(plot(0.0, halfFrontage = 4.0), plot(9.0, halfFrontage = 4.0), plot(60.0, halfFrontage = 4.0))

    val claims = TownLandmarks.of(narrow, listOf(0, 1, 2), listOf(BuildingFunction.INN), ::innOn) { true }

    assertEquals(listOf(listOf(0, 1)), claims.map { it.lots })
  }

  @Test
  fun `no two landmarks share a plot, and a dwelling does not stand in for one`() {
    val lots = listOf(plot(0.0), plot(20.0))
    val wanted = listOf(BuildingFunction.INN, BuildingFunction.INN, BuildingFunction.TEMPLE)

    val claims = TownLandmarks.of(lots, listOf(0, 1), wanted, ::innOn) { true }

    assertEquals(listOf(listOf(0), listOf(1)), claims.map { it.lots })
    assertTrue(claims.all { it.building.function == BuildingFunction.INN })
  }

  private fun plot(x: Double, halfFrontage: Double = 8.0): Lot {
    return Lot(Vec2d(x, 0.0), Vec2d(0.0, 1.0), halfFrontage, 10.0, 0, 0.0)
  }

  /** An inn where the plot is wide enough for one, a cottage for a temple, which no plot here holds. */
  private fun innOn(lot: Lot, function: BuildingFunction, index: Int): Building? {
    val prefab = if (function == BuildingFunction.INN) INN else COTTAGE
    if (!PlacedPrefab.fits(prefab, lot.inwards, lot.halfFrontage, lot.halfDepth)) return null

    return Building(
      centre = lot.centre,
      bearing = lot.inwards,
      halfLength = prefab.depth / 2.0,
      halfWidth = prefab.width / 2.0,
      function = function,
      storeys = prefab.storeys,
      wall = WallMaterial.TIMBER,
      roof = RoofMaterial.THATCH,
      roofShape = RoofShape.GABLE,
      floorElevation = 0.0,
      grammarSeed = index.toLong(),
      doorBearing = -lot.inwards,
      prefab = PlacedPrefab.near(prefab, lot.centre, lot.inwards)
    )
  }

  private companion object {
    val INN = BuildingPrefabs.ALL.first { it.name == "inn" }
    val COTTAGE = BuildingPrefabs.ALL.first { it.name == "cottage" }
  }
}
