package net.bestia.zone.faction

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.covenant.CovenantResult
import net.bestia.zone.faction.deed.FactionDeed
import org.springframework.boot.context.properties.ConfigurationProperties
import kotlin.math.exp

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
  val covenant: Covenant = Covenant(),
  val advantage: Advantage = Advantage(),
  val temples: Temples = Temples(),
) {

  /** Where a Cornerstone may go down and how long its site waits for work, see factions.md#raising-a-temple. */
  data class Temples(
    val minTempleDistanceMetres: Double = 1500.0,
    /** From the province's town, so a temple never stands inside one. */
    val minTownDistanceMetres: Double = 400.0,
    /** The work a temple takes with one member building, before skills or the phases' materials. */
    val buildHours: Double = 20.0,
    val siteIdleHours: Long = 72,
    /**
     * The materials each of a temple's three phases asks for, by item identifier. Work on the site may reach a third
     * of the whole per phase delivered.
     */
    val phases: List<Map<String, Int>> = listOf(
      mapOf("cut_stone" to 200, "plank" to 120, "nails" to 60),
      mapOf("brick" to 300, "iron_ingot" to 60, "glass" to 40),
      mapOf("gold_bar" to 10, "mana_crystal" to 30, "cut_stone" to 100),
    ),
    /** A finished temple's health and defense, and what each level of fortification adds. */
    val hp: Int = 30_000,
    val defense: Int = 60,
    val hpPerLevel: Int = 3_000,
    val defensePerLevel: Int = 10,
    /** A fortification step costs this many coins times the level it builds toward. */
    val stepCoinsPerLevel: Long = 500,
    /** The citadel: built like a temple once the Order has this many standing, with longer lists and more health. */
    val citadelNeedsTemples: Int = 3,
    /** A member needs this rank to be given a Citadel Cornerstone. */
    val citadelRank: Int = 4,
    val citadelBuildHours: Double = 60.0,
    val citadelHp: Int = 90_000,
    val citadelPhases: List<Map<String, Int>> = listOf(
      mapOf("cut_stone" to 600, "plank" to 360, "nails" to 180),
      mapOf("brick" to 900, "iron_ingot" to 180, "glass" to 120),
      mapOf("gold_bar" to 30, "mana_crystal" to 90, "cut_stone" to 300),
    ),
    /** How far from its temple a member may cast the temple's skills, in tiles. */
    val reachTiles: Long = 20,
    /** A member who prays at its temple gets this share of its Order's signature strength for an hour. */
    val blessingPercent: Int = 2,
    /** What a temple rite moves: mana motes, over this radius in metres around the temple. */
    val riteMotes: Double = 3_000.0,
    val riteRadiusMetres: Double = 1_500.0,
    /** The Circle's band: Counterweight moves the mana toward it. */
    val manaBandLow: Double = 0.45,
    val manaBandHigh: Double = 0.55,
    /** What every unit handed over for a temple raises its giver in their Order. Building it pays EXP, giving does not. */
    val rankPointsPerUnit: Long = 1,
    /** A temple's priest or other servant who was killed comes back this long after, while the temple stands. */
    val npcReturnMinutes: Long = 60,
    /** What the priest asks for lifting every harmful effect from a member. */
    val cleanseCoins: Long = 500,
    /** The blessings the priest sells: Pilgrim's Insight raises EXP gained, Last Rites spare it on one death. */
    val insightCoins: Long = 2_500,
    val insightMinutes: Long = 60,
    val insightExpPercent: Int = 10,
    val lastRitesCoins: Long = 4_000,
    val lastRitesMinutes: Long = 120,
    /** A temple keeps this many hired guards, one more per two levels of fortification, twice that at a citadel. */
    val guardBaseCap: Int = 2,
    val guardCoins: Long = 20_000,
    /** A guard's level, and what each level of the temple's fortification adds to it. */
    val guardBaseLevel: Int = 50,
    val guardLevelPerTempleLevel: Int = 3,
    /** How far from the Cornerstone a guard roams, and guards a member, in tiles. */
    val guardRoamTiles: Long = 25,
    /** What a temple's Quartermaster sells its Order's members, by item identifier, and for how many coins each. */
    val quartermasterPrices: Map<String, Long> = mapOf(
      "rift_salt" to 400,
      "sigil_shard" to 1_500,
      "seers_candle" to 150,
      "temple_road_scroll" to 2_000,
    ),
  )

  /** How last world's Advantage Points become a buff, see factions.md#faction-advantages. */
  data class Advantage(
    /** The curve's scale: at this many points the buff is about 63% of its ceiling. */
    val curvePoints: Double = 240.0,
    val maxPercent: Double = 20.0,
    val maxExpPercent: Double = 10.0,
  ) {

    fun percentFor(points: Int): Int {
      return onCurve(points, maxPercent)
    }

    fun expPercentFor(points: Int): Int {
      return onCurve(points, maxExpPercent)
    }

    /** Approaches [ceiling] and never reaches it: each point is worth less than the last. Rounded down for that. */
    private fun onCurve(points: Int, ceiling: Double): Int {
      return (ceiling * (1 - exp(-points / curvePoints))).toInt()
    }
  }

  fun rankFor(points: Long): Int {
    return rankPoints.count { points >= it }
  }

  /** How a Covenant week is scored, see factions.md#self-tuning-quota. */
  data class Covenant(
    /** The first weeks of a world set no quota. They give the quota its first data. */
    val footholdWeeks: Int = 2,
    val quotaFloor: Long = 20,
    /** The quota asks the score per active member of this many past weeks, times [baselineMargin]. */
    val baselineWeeks: Int = 3,
    val baselineMargin: Double = 1.1,
    /** Above 0, a large Order has to do more per member than a small one. */
    val growthExponent: Double = 0.4,
    /** The most a quota may change from one week to the next, as a share of the last one. */
    val maxStep: Double = 0.25,
    val exceededAt: Double = 1.3,
    /** A fixed quota for an Order switches its self-tuning off. */
    val quotaOverride: Map<Faction, Long> = emptyMap(),
    val missedPoints: Int = 1,
    val metPoints: Int = 2,
    val exceededPoints: Int = 3,
    /** The Neglect Clause: an Order is paid the world-end tally only if it met this many of the last weeks. */
    val neglectWeeks: Int = 3,
    val neglectMet: Int = 2,
    /** The lowest Order banks at least this share of the highest Order's total. */
    val catchUpShare: Double = 0.4,
  ) {

    fun advantagePointsFor(result: CovenantResult): Int {
      return when (result) {
        CovenantResult.FOOTHOLD -> 0
        CovenantResult.MISSED -> missedPoints
        CovenantResult.MET -> metPoints
        CovenantResult.EXCEEDED -> exceededPoints
      }
    }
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
    val seedSealed: Int = 10,
    val wardEmptied: Int = 3,
    val seedQuickened: Int = 6,
    val seedHeld: Int = 3,
    val templeBuilt: Int = 50,
    val templeStanding: Int = 20,
    val templeRazed: Int = 60,
    val citadelStanding: Int = 60,
    val templeRite: Int = 8,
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
        FactionDeed.SEED_SEALED -> seedSealed
        FactionDeed.WARD_EMPTIED -> wardEmptied
        FactionDeed.SEED_QUICKENED -> seedQuickened
        FactionDeed.SEED_HELD -> seedHeld
        FactionDeed.TEMPLE_BUILT -> templeBuilt
        FactionDeed.TEMPLE_STANDING -> templeStanding
        FactionDeed.TEMPLE_RAZED -> templeRazed
        FactionDeed.CITADEL_STANDING -> citadelStanding
        FactionDeed.TEMPLE_RITE -> templeRite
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
