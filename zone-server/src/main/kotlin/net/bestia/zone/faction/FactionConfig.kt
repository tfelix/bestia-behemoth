package net.bestia.zone.faction

import net.bestia.zone.faction.deed.FactionDeed
import org.springframework.boot.context.properties.ConfigurationProperties

/** See the Factions page in the docs. */
@ConfigurationProperties(prefix = "faction")
data class FactionConfig(
  /** A master below this level cannot swear to an Order. */
  val minSwearLevel: Int = 40,
  /** How many mana crystals the Novitiate of Eternity or Chaos asks for. */
  val novitiateOfferings: Int = 3,
  val novitiateDays: Long = 30,
  val warZone: WarZone = WarZone(),
  /** The Covenant scores the Orders once per this many real days. */
  val covenantWeekDays: Long = 7,
  val deeds: Deeds = Deeds(),
  val influence: Influence = Influence(),
  /** The rank points a member needs for rank 1, 2, ... 5. Rank skills unlock by rank, see FactionSkillGrant. */
  val rankPoints: List<Long> = listOf(0, 50, 200, 600, 1500),
) {

  fun rankFor(points: Long): Int {
    return rankPoints.count { points >= it }
  }

  data class Influence(
    /** What a Covenant week's deeds still count for, per week that has passed since. */
    val weeklyDecay: Double = 0.8,
    /** How much of its signature strength an Order's Ascendancy grants, in percent. */
    val ascendancyPercent: Int = 3,
  )

  /** The points each deed earns, for the Order's tally and the master's rank alike. */
  data class Deeds(
    val riftSealed: Int = 10,
    val storeRaised: Int = 5,
    val riftKindled: Int = 4,
    val kindledRiftCollapsed: Int = 10,
    val riftTempered: Int = 3,
    val storeBroken: Int = 5,
    /** A deed of the Circle counts this many times where rivals did deeds in the province that week. */
    val contestedFactor: Int = 2,
  ) {

    fun pointsFor(deed: FactionDeed): Int {
      return when (deed) {
        FactionDeed.RIFT_SEALED -> riftSealed
        FactionDeed.STORE_RAISED -> storeRaised
        FactionDeed.RIFT_KINDLED -> riftKindled
        FactionDeed.KINDLED_RIFT_COLLAPSED -> kindledRiftCollapsed
        FactionDeed.RIFT_TEMPERED -> riftTempered
        FactionDeed.STORE_BROKEN -> storeBroken
      }
    }
  }

  /** When rival kills open a war zone, how big it is and how long it stays open. Distances in metres. */
  data class WarZone(
    val radiusMetres: Double = 1000.0,
    val lingerMinutes: Long = 30,
    /** This many rival kills within [killWindowMinutes] and [killAreaMetres] of each other open a zone. */
    val kills: Int = 3,
    val killWindowMinutes: Long = 10,
    val killAreaMetres: Double = 300.0,
  )
}
