package net.bestia.worldgen.fields

import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import kotlin.math.max
import kotlin.math.min

/**
 * Metres to the nearest cell of the sea as it finally lies. [LayerId.DISTANCE_TO_OCEAN] is the climate's, measured
 * before erosion and ice moved the coast, which can be by twenty kilometres.
 */
object SeaDistance {

  /** A world without a sea is as far from it as the world is wide. */
  fun of(waterLevel: FloatLayer, lakeId: IntLayer): FloatLayer {
    val region = waterLevel.region
    val metres = region.resolution.metresPerCell
    val distance = DistanceTransform.euclideanMetres(region.width, region.height, metres) { x, y ->
      val cellX = region.minX + x
      val cellY = region.minY + y
      !waterLevel[cellX, cellY].isNaN() && lakeId[cellX, cellY] == 0
    }

    val farthest = max(region.width, region.height) * metres
    for (i in distance.data.indices) distance.data[i] = min(distance.data[i], farthest)

    return distance.toLayer(LayerId.DISTANCE_TO_OCEAN, region)
  }
}
