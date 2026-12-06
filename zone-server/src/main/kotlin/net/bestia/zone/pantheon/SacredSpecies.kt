package net.bestia.zone.pantheon

import net.bestia.worldgen.core.GenRng
import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.world.SettlementLoreService
import kotlin.math.hypot

/**
 * Which one species a town spares: a wild species of its god's sacred kind that has dens near the town.
 *
 * Read from the dens rather than from habitats, so the sacred species is one a player actually meets there. The
 * search widens once; a town whose land holds none of the kind spares nothing.
 */
object SacredSpecies {

  /** A stocked den, positions in metres. */
  class Den(val species: Long, val kind: BestiaKind, val x: Double, val y: Double)

  fun pick(dens: List<Den>, kind: BestiaKind, x: Double, y: Double, worldSeed: Long, settlement: Int): Long? {
    for (reach in REACHES) {
      val counts = dens
        .filter { it.kind == kind && hypot(it.x - x, it.y - y) <= reach }
        .groupingBy { it.species }
        .eachCount()
        .toSortedMap()
      if (counts.isEmpty()) continue

      // Weighted by den count, so the common beast of the land is the likely one.
      var roll = GenRng.hashUnit(worldSeed, settlement.toLong(), SALT) * counts.values.sum()
      for ((species, count) in counts) {
        roll -= count
        if (roll < 0.0) return species
      }
      return counts.lastKey()
    }

    return null
  }

  private val REACHES = listOf(4_000.0, SettlementLoreService.NEARBY_RANGE)
  private const val SALT = 0x5ACEL
}
