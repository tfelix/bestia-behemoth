package net.bestia.zone.townsfolk.ecs

import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.pop.BusinessCatalogue
import net.bestia.worldgen.pop.Household
import net.bestia.worldgen.pop.Households
import net.bestia.worldgen.pop.Kinship
import net.bestia.worldgen.pop.Member
import net.bestia.worldgen.pop.Sector
import net.bestia.zone.townsfolk.domain.Occupation
import net.bestia.zone.townsfolk.domain.OccupationCatalogue
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.structure.prefab.AnchorKind
import net.bestia.zone.structure.prefab.BuildingAnchors
import net.bestia.zone.world.settlement.SettlementSite
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.townsfolk.perception.LanternRoutes
import java.util.concurrent.ConcurrentHashMap
import org.springframework.stereotype.Service

/**
 * Where a household lives, where it works, and what its people do.
 *
 * All of it derived, none of it stored. `Households.one` rebuilds a household from the settlement's seed
 * without expanding any other, and a house is an index into [SettlementSite.buildings], which has a fixed
 * order for this reason - so the same person comes back to the same door after the town has been empty
 * for a week, with nothing written down in between.
 */
@Service
class HouseholdPlacement(
  private val sites: SettlementSiteIndex,
  private val occupations: OccupationCatalogue,
  private val config: TownsfolkResidencyConfig,
  private val lanterns: LanternRoutes,
  /** Beds and counters inside the buildings. Without it everybody lives and works on the doorstep. */
  private val anchors: BuildingAnchors? = null,
) {

  /** Settlement -> the household whose head lights its lanterns, or -1 for none. Derived once each. */
  private val lamplighters = ConcurrentHashMap<Int, Int>()

  /** Settlement -> the guard household that keeps watch at the temple, or -1 for none. Derived once each. */
  private val templeGuards = ConcurrentHashMap<Int, Int>()

  /**
   * @param household the expansion of the settlement's seed at this index
   * @param residents indices into [Household.members] of the people who are out of doors
   * @param workplace null for somebody with nowhere in particular to be - a town with no barn for its
   *   farmers, or a trade whose shop this settlement does not have
   */
  class Placement(
    val settlement: Int,
    val household: Household,
    val residents: List<Int>,
    /** The house's doorstep. */
    val home: Vec3L,
    /** The house's prop id. What tells somebody with a door from somebody standing in a field. */
    val homeBuilding: Long,
    /** Where the household works: a counter or a workbench inside, or the workplace's doorstep where it has none. */
    val workplace: Vec3L?,
    /** The house's beds. Empty for a house with none, whose people sleep on the doorstep. */
    val beds: List<Vec3L> = emptyList(),
  ) {

    /** Where [member] sleeps: a bed of their own, shared round when the household outnumbers the beds. */
    fun bedOf(member: Int): Vec3L {
      if (beds.isEmpty()) return home

      return beds[residents.indexOf(member).coerceAtLeast(0) % beds.size]
    }
  }

  /** @return null when the settlement has no people, no houses to put them in, or no house left for this one */
  fun of(settlement: Int, household: Int): Placement? {
    val site = sites.siteOf(settlement) ?: return null
    val summary = site.population ?: return null
    if (household !in 0 until summary.householdCount) return null

    val homes = site.buildingsOf(BuildingFunction.RESIDENCE)
    if (homes.isEmpty()) return null

    val expanded = Households.one(summary, household)
    // One household per house. A town has about one residence per ten inhabitants but one household per
    // five, so wrapping the list gave every front door two families and put the second one on the street.
    val house = homes.getOrNull(household) ?: return null

    return Placement(
      settlement = settlement,
      household = expanded,
      residents = residentsOf(summary.seed, expanded),
      home = sites.doorstepOf(house),
      homeBuilding = house.propId,
      workplace = templePostOf(site, household) ?: workplaceOf(site, expanded, household)?.let { postIn(it, household) },
      beds = anchors?.anchorsOf(house, AnchorKind.BED).orEmpty(),
    )
  }

  /**
   * Where in [building] a household stands to work: its counter, or its workbench, inside. Two households of one
   * trade in one building take its spots in turn. The doorstep for a building with neither.
   */
  private fun postIn(building: SettlementSite.Building, household: Int): Vec3L {
    val posts = anchors?.firstOf(building, AnchorKind.COUNTER, AnchorKind.WORK).orEmpty()
    if (posts.isEmpty()) return sites.doorstepOf(building)

    return posts[household % posts.size]
  }

  /**
   * Which of a household is out in the town, and which is only ever a number in the census.
   *
   * The head always, because a household's trade is the head's and a town staffed by its children keeps
   * no shops. The rest by draw rather than by kinship rank: at one or two people a house a rank order
   * would seat the spouse every time and leave no child standing anywhere in the world, and a child is
   * somebody the player can talk to.
   */
  private fun residentsOf(seed: Long, household: Household): List<Int> {
    val spread = config.maxPerHome - config.minPerHome + 1
    val drawn = GenRng.hashUnit(seed, household.index.toLong(), HOME_SIZE_SALT)
    val wanted = (config.minPerHome + (drawn * spread).toInt()).coerceAtMost(household.members.size)

    val rest = (1 until household.members.size)
      .sortedBy { GenRng.hashUnit(seed, household.index.toLong(), it.toLong(), RESIDENT_SALT) }
      .take(wanted - 1)

    return (listOf(HEAD) + rest).sorted()
  }

  /**
   * How far this person's own day sits off the hours their occupation states, in minutes.
   *
   * Drawn from the three indices that *are* a person, so it survives the destroy and rebuild that walking
   * through a door costs them - an entity id would give them a new timetable every time they came out.
   * Zero when the town keeps punctual hours.
   *
   * One number for the whole day rather than one per boundary; see
   * [net.bestia.zone.ai.core.state.HourWindow.coversMinute].
   */
  fun dayOffsetOf(settlement: Int, household: Int, member: Int): Int {
    val spread = occupations.dayJitterMinutes()
    if (spread == 0) return 0

    val drawn = GenRng.hashUnit(
      settlement.toLong(), household.toLong(), member.toLong(), DAY_OFFSET_SALT
    )

    return (drawn * (2 * spread + 1)).toInt() - spread
  }

  /**
   * What one member of a household does.
   *
   * Children are children whatever the household keeps, and everybody else takes the household's trade -
   * an apprentice and a servant work where the head works, which is what those kinships mean. Where no
   * occupation exists for the trade yet, they are labourers rather than unemployed: a town of people with
   * nothing to do at all reads worse than a town of people carrying things about, and the trade will get
   * its own occupation later.
   */
  fun occupationFor(household: Household, member: Member, settlement: Int = NO_SETTLEMENT): Occupation {
    if (member.kinship == Kinship.CHILD) return occupations.getOrThrow(CHILD)

    // One household in a settlement with lanterns keeps them: the first whose head would otherwise only be a
    // labourer, so nobody's trade is taken from them to light the road.
    if (settlement != NO_SETTLEMENT && member === household.head && household.index == lamplighterOf(settlement)) {
      occupations.all().firstOrNull { it.id == LAMPLIGHTER }?.let { return it }
    }

    return tradeOf(household)
  }

  /** What a household's head does by trade, without the lamplighter rule. */
  private fun tradeOf(household: Household): Occupation {

    val trade = household.business.takeIf { it >= 0 }?.let { BusinessCatalogue.ALL[it].id }
    val kept = trade?.let { id -> occupations.all().firstOrNull { it.businessType == id } }

    return kept
      ?: occupations.getOrThrow(if (household.sector == Sector.FARM) FARMER else LABOURER)
  }

  /**
   * A building of the household's trade, or a barn for a farming one.
   *
   * Indexed by the household rather than by a count of who else keeps this trade, because the households
   * of one trade are contiguous - `Households.one` walks the roster in catalogue order - so the modulo
   * spreads them over that trade's buildings without anybody having to expand the rest of the town.
   */
  /**
   * The household whose head is this settlement's lamplighter, or -1 when it has no lanterns or no labourer.
   *
   * The first labourer household by index, found by expanding households one at a time from the start: a
   * town's first few are enough, since most households of a working town are labourers or farmers.
   */
  fun lamplighterOf(settlement: Int): Int = lamplighters.computeIfAbsent(settlement) { index ->
    if (!lanterns.hasLanterns(index)) return@computeIfAbsent -1
    val summary = sites.siteOf(index)?.population ?: return@computeIfAbsent -1
    (0 until summary.householdCount).firstOrNull { i ->
      val household = Households.one(summary, i)
      tradeOf(household).id == LABOURER
    } ?: -1
  }

  /**
   * The household whose head keeps watch at the temple, or -1 when the town has no temple or no guard. The first
   * guard household by index, as [lamplighterOf] finds its labourer: the temple's treasury box holds what the town
   * keeps, and one guard stands beside it through the day shift.
   */
  fun templeGuardOf(settlement: Int): Int = templeGuards.computeIfAbsent(settlement) { index ->
    val site = sites.siteOf(index) ?: return@computeIfAbsent -1
    val summary = site.population ?: return@computeIfAbsent -1
    if (site.buildingsOf(BuildingFunction.TEMPLE).isEmpty()) return@computeIfAbsent -1
    (0 until summary.householdCount).firstOrNull { i -> tradeOf(Households.one(summary, i)).id == GUARD } ?: -1
  }

  /** The temple door, across from the box, for the temple's guard; null for everybody else. */
  private fun templePostOf(site: SettlementSite, household: Int): Vec3L? {
    if (household != templeGuardOf(site.index)) return null
    val door = site.buildingsOf(BuildingFunction.TEMPLE).firstOrNull()?.let(sites::doorstepOf) ?: return null

    return Vec3L(door.x + ACROSS_FROM_THE_BOX, door.y, door.z)
  }

  private fun workplaceOf(site: SettlementSite, household: Household, index: Int): SettlementSite.Building? {
    val candidates = when {
      household.business >= 0 -> site.buildingsFor(household.business)
      household.sector == Sector.FARM -> site.buildingsOf(BuildingFunction.FARM)
      else -> emptyList()
    }

    return candidates.getOrNull(index % candidates.size.coerceAtLeast(1))
  }

  private companion object {
    const val CHILD = "child"
    const val FARMER = "farmer"
    const val LABOURER = "labourer"
    const val LAMPLIGHTER = "lamplighter"
    const val GUARD = "guard"

    /** The box stands four units to one side of the temple door, see `ReliquaryBootRunner`; the guard on the other. */
    const val ACROSS_FROM_THE_BOX = 4L

    /** No settlement given: the lamplighter rule is skipped, and only the household's trade decides. */
    const val NO_SETTLEMENT = -1

    /** `Households.membersOf` puts the head first, and `Household.head` reads it back that way. */
    const val HEAD = 0

    // One salt per question, as the lattice and the town's memories already do.
    const val HOME_SIZE_SALT = 0xD00_1L
    const val RESIDENT_SALT = 0xD00_2L
    const val DAY_OFFSET_SALT = 0xD00_3L
  }
}
