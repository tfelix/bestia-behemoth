package net.bestia.zone.world.settlement

import net.bestia.worldgen.civ.BuildingChannels
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.pop.PopulationSummary
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.vector.Vec2d

/**
 * One settlement's buildings and businesses, as the runtime needs them.
 *
 * The generator already decides all of this - where every house stands, which way its door faces, and which
 * trade occupies it - and then throws the join away: a `BUSINESS` marker knows its settlement and its trade
 * but not which building hosts it, and nothing anywhere keeps a building list. This is that join, made once
 * per settlement.
 *
 * Positions are metres, matching the feature store. A caller placing an entity converts.
 */
class SettlementSite(
  val index: Int,
  val centre: Vec2d,
  val tier: SettlementTier,
  val population: PopulationSummary?,
  unordered: List<Building>
) {

  /**
   * Every building here, in a fixed order.
   *
   * Sorted by [Building.propId], which is a function of where the building stands and therefore the same
   * on every run and every machine. The order is load-bearing: households are given a house by index into
   * this list, so a settlement whose buildings came back in a different order would rehouse the whole town.
   * What comes out of the feature index is bucket order, which is deterministic today and is not a promise.
   */
  val buildings: List<Building> = unordered.sortedBy { it.propId }

  /**
   * @param propId what this building is called once it is a prop a player can knock down
   * @param door the doorstep, already stood off the wall - see [DoorPoint]
   */
  class Building(
    val propId: Long,
    val function: BuildingFunction,
    val centre: Vec2d,
    val door: Vec2d,
    val floorElevation: Double,
    /** Index into `BusinessCatalogue.ALL` for the trade working here, or -1 for an unoccupied building. */
    val businessType: Int,
    /** The prefab it is built from, or null for one with none. Where its beds and counters are follows from it. */
    val prefab: Prefab? = null,
  )

  /**
   * Which prefab a building is, and how the town set it down: turned [turns] quarter turns about the voxel
   * ([originX], [originY]) its own cell (0, 0) went to. Worldgen's `PlacedPrefab`.
   */
  data class Prefab(val id: Int, val turns: Int, val originX: Long, val originY: Long) {

    companion object {

      /** Null for a footprint with no prefab channels: a fortification, or one built by hand in a test. */
      fun of(footprint: FootprintFeature): Prefab? {
        return runCatching {
          Prefab(
            id = footprint.attribute(BuildingChannels.PREFAB).toInt(),
            turns = footprint.attribute(BuildingChannels.PREFAB_TURNS).toInt(),
            originX = footprint.attribute(BuildingChannels.PREFAB_ORIGIN_X).toLong(),
            originY = footprint.attribute(BuildingChannels.PREFAB_ORIGIN_Y).toLong()
          )
        }.getOrNull()
      }
    }
  }

  private val byFunction: Map<BuildingFunction, List<Building>> = buildings.groupBy { it.function }
  private val byPropId: Map<Long, Building> = buildings.associateBy { it.propId }

  fun buildingsOf(function: BuildingFunction): List<Building> {
    return byFunction[function].orEmpty()
  }

  /** Every building whose trade is [businessType], in [buildings] order. */
  fun buildingsFor(businessType: Int): List<Building> {
    return buildings.filter { it.businessType == businessType }
  }

  fun buildingOf(propId: Long): Building? {
    return byPropId[propId]
  }
}
