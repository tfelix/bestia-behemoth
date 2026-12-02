package net.bestia.zone.blackboard

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "blackboard")
data class BlackboardConfig(

  /** The runs a poster may pick, in days, and the fee each costs in percent of the pay. A longer run costs more. */
  val feePercentByDays: Map<Int, Int> = mapOf(1 to 3, 3 to 5, 7 to 8),

  /** Quests one master may have open on the boards at once. */
  val maxOpenPerMaster: Int = 10,

  /** How long a withdrawn quest still takes hand-ins, so nobody on the way loses their pay. */
  val withdrawNotice: Duration = Duration.ofHours(1),

  /** Bounds a client also enforces, so a quest's pay always fits a stack of coins. */
  val maxAmount: Int = 9_999,
  val maxCoinsEach: Long = 100_000,

  /** The collateral of an assigned commission: this many coins per level of what it is about... */
  val collateralPerLevel: Long = 20,

  /** ...or this share of the reward in percent, whichever is more. */
  val collateralRewardPercent: Int = 25,

  /** The job times a poster may give an assigned commission. */
  val minJobTime: Duration = Duration.ofMinutes(15),
  val maxJobTime: Duration = Duration.ofDays(3),

  /** The EXP of a commission: this share of what the same time spent fighting at its danger level earns... */
  val expShare: Double = 0.5,

  /** ...but never more than this share of that level. */
  val expMaxLevelShare: Double = 0.25,

  /** Work shorter than this pays no EXP at all, only its gold. */
  val expTrivialSeconds: Double = 60.0,

  /** A Transport crate this heavy, in weight units, takes twice the effort of an empty one. */
  val transportHeavyWeight: Int = 2_000,

  /** A species bounty counts kills this far around the board it was posted at. */
  val bountyRadiusMetres: Long = 2_000,

  /** How long one kill of a bounty is taken to take, for its EXP. */
  val bountySecondsPerKill: Double = 30.0,

  /** How long a world boss is taken to take to bring down, for a bounty's EXP. */
  val bountyBossSeconds: Double = 600.0,

  /** How long hunting down a marked player is taken to take, for an outlaw bounty's EXP. */
  val bountyOutlawSeconds: Double = 300.0,

  /** What a boss adds to its species' level, as in the EXP of the kill. */
  val bountyBossLevelBonus: Int = 5,

  /** How close the guard must be when its issuer arrives, in metres. */
  val bodyguardReachMetres: Long = 50,

  /** How long one unit of a Gather commission is taken to take to gather. */
  val gatherSecondsPerUnit: Double = 8.0,

  /** How weariness scales the EXP of the 1st, 2nd... commission within [wearinessWindow]; the last step holds on. */
  val weariness: List<Double> = listOf(1.0, 1.0, 1.0, 0.67, 0.34, 0.0),
  val wearinessWindow: Duration = Duration.ofHours(24),
)
