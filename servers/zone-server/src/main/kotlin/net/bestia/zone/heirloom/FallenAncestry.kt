package net.bestia.zone.heirloom

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.EventKind
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.core.SiteKind
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.world.SettlementLoreService

/**
 * Which family each fallen soldier belongs to.
 *
 * Nobody below the ruling houses has a name in the chronicle, so the soldier is one of a town's own: the family
 * lives in one of the towns nearest his field, and each family lost at most one. A family that claims an old house
 * is asked first, so its heirloom carries the house's name. Pure, so the same world always gives the same families.
 */
object FallenAncestry {

  /** One fallen soldier's marker, as the dressing stage wrote it. */
  data class Fallen(val site: Int, val order: Int, val at: Vec2d)

  /**
   * A standing town that may have lost somebody.
   *
   * @param households how many of its households have a house to live in, so a family asked for is out of doors
   * @param claims household → the old house it claims to come down from
   */
  class Town(val settlement: Int, val at: Vec2d, val households: Int, val claims: Map<Int, Int>)

  fun assign(fallen: List<Fallen>, towns: List<Town>, chronicle: Chronicle, worldSeed: Long): List<Heirloom> {
    val taken = towns.associate { it.settlement to HashSet<Int>() }

    return fallen.sortedWith(compareBy({ it.site }, { it.order })).mapNotNull { one ->
      val town = familyTownOf(one, towns, taken) ?: return@mapNotNull null
      val household = householdOf(one, town, taken.getValue(town.settlement), worldSeed)
      taken.getValue(town.settlement) += household

      Heirloom(
        site = one.site,
        order = one.order,
        at = one.at,
        settlement = town.settlement,
        household = household,
        ancestorSeed = GenRng.hash(worldSeed, one.site.toLong(), one.order.toLong(), ANCESTOR_SALT),
        cause = causeOf(one, chronicle),
        house = town.claims[household],
      )
    }
  }

  /** Of the towns nearest the field, the one that has lost the fewest so far: no town takes a whole battlefield. */
  private fun familyTownOf(one: Fallen, towns: List<Town>, taken: Map<Int, Set<Int>>): Town? {
    return towns
      .filter { it.at.distanceTo(one.at) <= SettlementLoreService.NEARBY_RANGE }
      .filter { taken.getValue(it.settlement).size < it.households }
      .sortedBy { it.at.distanceTo(one.at) }
      .take(NEAREST_TOWNS)
      .minByOrNull { taken.getValue(it.settlement).size }
  }

  private fun householdOf(one: Fallen, town: Town, taken: Set<Int>, worldSeed: Long): Int {
    town.claims.keys.sorted().firstOrNull { it < town.households && it !in taken }?.let { return it }

    val start = (GenRng.hashUnit(worldSeed, one.site.toLong(), one.order.toLong(), HOUSEHOLD_SALT) * town.households).toInt()
    return (0 until town.households).map { (start + it) % town.households }.first { it !in taken }
  }

  /** The battle on his field he fell in, or the end of his town. */
  private fun causeOf(one: Fallen, chronicle: Chronicle): Int? {
    val site = chronicle.sites.getOrNull(one.site) ?: return null
    val events = when (site.kind) {
      SiteKind.BATTLEFIELD -> chronicle.eventsOf(Actor(ActorType.SITE, site.index)).filter { it.kind == EventKind.BATTLE }
      else -> {
        val ending = chronicle.settlements.getOrNull(site.settlement)?.ruinCause
        chronicle.eventsOf(Actor(ActorType.SETTLEMENT, site.settlement)).filter { it.kind == ending }
      }
    }
    if (events.isEmpty()) return null

    return events.sortedBy { it.id }[one.order % events.size].id
  }

  /** A family lives in one of the few towns nearest where he fell, as soldiers came from close by. */
  private const val NEAREST_TOWNS = 3

  private const val ANCESTOR_SALT = 0x414E4345L
  private const val HOUSEHOLD_SALT = 0x484F5553L
}
