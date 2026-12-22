package net.bestia.worldgen.fields

import net.bestia.worldgen.core.CellRegion
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.Resolution
import kotlin.test.Test
import kotlin.test.assertEquals

class SeaDistanceTest {

  private val region = CellRegion.world(9, 9, Resolution.KILOMETRE)
  private val lakeId = IntLayer.filled(LayerId.LAKE_ID, region).also { it[6, 4] = 1 }
  private val waterLevel = FloatLayer.filled(LayerId.WATER_LEVEL, region, Float.NaN).also { it[6, 4] = 40f }

  @Test
  fun `the sea counts and a lake does not`() {
    waterLevel[1, 4] = 0f

    val distance = SeaDistance.of(waterLevel, lakeId)

    assertEquals(0f, distance[1, 4])
    assertEquals(3_000f, distance[4, 4])
    assertEquals(5_000f, distance[6, 4])
  }

  @Test
  fun `without a sea everything is a world's width away from it`() {
    assertEquals(9_000.0, SeaDistance.of(waterLevel, lakeId).sampleBilinear(4_700.0, 4_300.0))
  }
}
