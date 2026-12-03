package net.bestia.worldgen.resource

import kotlin.math.max

/**
 * How much gold a world of a given size holds.
 *
 * What sizes a new world against the population it is meant to carry: a currency backed by the gold in
 * the ground is only as large as the ground, so "how many players" and "how many square kilometres" turn
 * out to be the same question. The caller searches this for an area rather than inverting it, because the
 * lode floor makes it flat over every small world and a closed form would have to pretend otherwise.
 *
 * [ResourceStage] sizes gold from the same numbers, so the lode and placer budgets here are what a world
 * gets. Only the small-vein floor ([GoldParams.minVeinTons]) can push a world slightly above them.
 */
object GoldEndowment {

  /** Lode and placer together, in metric tons, for a world of [areaSqMetres]. */
  fun tonsIn(areaSqMetres: Double, params: ResourceParams = ResourceParams()): Double {
    return lodeTonsIn(areaSqMetres, params) * (1.0 + params.gold.placerShareOfLode)
  }

  /**
   * The lode total: the abundance, except where [GoldParams.minLodeTons] overrules it.
   *
   * Below roughly 157 km the floor is what a world gets, so a small world is richer per square kilometre
   * than a large one and cannot be sized from its area alone.
   */
  fun lodeTonsIn(areaSqMetres: Double, params: ResourceParams = ResourceParams()): Double {
    val gold = MinableOre.GOLD
    val byAbundance = gold.worldTons(areaSqMetres, params.ore.abundanceOf(gold))
    return max(params.gold.minLodeTons, byAbundance) * params.tonnageScale
  }

  /** Ore voxels a player has to break to recover [tons] of metal. */
  fun voxelsForTons(tons: Double, meanYieldKg: Double): Double {
    return OreBody.voxelsInTons(tons, meanYieldKg)
  }
}
