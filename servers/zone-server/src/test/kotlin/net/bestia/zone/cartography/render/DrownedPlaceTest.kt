package net.bestia.zone.cartography.render

import net.bestia.worldgen.core.CellRegion
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.Resolution
import net.bestia.worldgen.vector.FeatureId
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class DrownedPlaceTest {

  private val region = CellRegion(0, 0, CELLS, CELLS, Resolution.KILOMETRE)
  private val elevation = FloatLayer.filled(LayerId.ELEVATION, region, GROUND)
  private val lakeId = IntLayer.filled(LayerId.LAKE_ID, region).also { it[LAKE_CELL, LAKE_CELL] = 1 }
  private val waterLevel = FloatLayer.filled(LayerId.WATER_LEVEL, region, Float.NaN)
    .also { it[LAKE_CELL, LAKE_CELL] = GROUND + 0.4f }

  @Test
  fun `a site under a lake is not on the map, a town whose middle lies a little below its level is`() {
    assertEquals(true, isDrowned(FeatureKind.TOMB, LAKE_CELL))
    assertEquals(false, isDrowned(FeatureKind.SETTLEMENT, LAKE_CELL))
    assertEquals(false, isDrowned(FeatureKind.TOMB, LAKE_CELL + 3))
  }

  private fun isDrowned(kind: FeatureKind, cell: Int): Boolean {
    val middle = (cell + 0.5) * region.resolution.metresPerCell
    val marker = PointMarker(id = FeatureId(1L), kind = kind, position = Vec2d(middle, middle))

    return PlaceInk.isDrowned(elevation, lakeId, waterLevel, seaLevel = 0.0, marker)
  }

  private companion object {
    const val CELLS = 9
    const val LAKE_CELL = 3
    const val GROUND = 100f
  }
}
