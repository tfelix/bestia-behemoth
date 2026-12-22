package net.bestia.worldgen.voxel

import net.bestia.worldgen.core.CellRegion
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.Resolution
import kotlin.test.Test
import kotlin.test.assertEquals

/** A lake's water ends where the ground rises out of it, so its level has to be offered past its own cells. */
class LakeShoreTest {

  @Test
  fun `a lake one cell wide stands at its level up to the middle of the cells around it`() {
    for (offset in listOf(-990.0, -510.0, -490.0, 0.0, 490.0, 510.0, 990.0)) {
      assertEquals(LEVEL, levelAt(CENTRE + offset, CENTRE), "at $offset m east of the lake's middle")
      assertEquals(LEVEL, levelAt(CENTRE, CENTRE + offset), "at $offset m north of the lake's middle")
    }
  }

  @Test
  fun `past the cells around a lake the sea is the only standing water`() {
    assertEquals(SEA_LEVEL, levelAt(CENTRE + 1_010.0, CENTRE))
    assertEquals(SEA_LEVEL, levelAt(CENTRE, CENTRE - 1_010.0))
  }

  @Test
  fun `a lake below the sea does not draw down the sea beside it`() {
    val lakeId = IntLayer.filled(LayerId.LAKE_ID, region).also { it[LAKE_CELL, LAKE_CELL] = 1 }
    val waterLevel = FloatLayer.filled(LayerId.WATER_LEVEL, region, Float.NaN).also {
      it[LAKE_CELL, LAKE_CELL] = -8f
      it[LAKE_CELL + 1, LAKE_CELL + 1] = SEA_LEVEL.toFloat()
    }

    val inTheSea = SurfaceSampler.standingWaterAt(lakeId, waterLevel, SEA_LEVEL, CENTRE + 600.0, CENTRE + 600.0)
    val besideTheLake = SurfaceSampler.standingWaterAt(lakeId, waterLevel, SEA_LEVEL, CENTRE + 600.0, CENTRE + 400.0)

    assertEquals(SEA_LEVEL, inTheSea)
    assertEquals(-8.0, besideTheLake)
  }

  private fun levelAt(x: Double, y: Double): Double {
    return SurfaceSampler.standingWaterAt(lakeId, waterLevel, SEA_LEVEL, x, y)
  }

  private companion object {
    const val SEA_LEVEL = 0.0
    const val LEVEL = 312.0
    const val LAKE_CELL = 4

    /** The middle of the only lake cell, in metres. */
    const val CENTRE = LAKE_CELL * 1_000.0 + 500.0

    val region = CellRegion.world(9, 9, Resolution.KILOMETRE)
    val lakeId = IntLayer.filled(LayerId.LAKE_ID, region).also { it[LAKE_CELL, LAKE_CELL] = 1 }
    val waterLevel = FloatLayer.filled(LayerId.WATER_LEVEL, region, Float.NaN).also {
      it[LAKE_CELL, LAKE_CELL] = LEVEL.toFloat()
    }
  }
}
