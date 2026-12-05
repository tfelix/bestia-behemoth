package net.bestia.zone.item.mining.deposit

import net.bestia.worldgen.resource.OreBody
import net.bestia.worldgen.resource.ResourceType
import kotlin.math.hypot

/**
 * One generated orebody whose blocks can be counted.
 *
 * @param yields what its blocks dig up as: its own type, or aetherite where the rock around it is corrupted
 * @param expectedVoxels the ore blocks its tonnage stands for, until the ledger has counted the real ones
 */
class OreDeposit(
  val id: Long,
  val x: Double,
  val y: Double,
  val radius: Double,
  /** Metres from the ground down to the body's middle. */
  val depth: Double,
  val type: ResourceType,
  val yields: ResourceType,
  val expectedVoxels: Double,
) {

  /** Whether the column at [east], [north] (metres) lies over this body. */
  fun covers(east: Double, north: Double): Boolean {
    return distanceTo(east, north) <= radius
  }

  val halfHeight: Double
    get() {
      return radius * OreBody.VERTICAL_FLATTENING
    }

  fun distanceTo(east: Double, north: Double): Double {
    return hypot(east - x, north - y)
  }
}
