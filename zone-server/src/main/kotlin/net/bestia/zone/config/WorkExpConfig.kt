package net.bestia.zone.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * What work outside a fight pays in EXP: a job action as a share of the level its time is worth on [ExpCurveConfig],
 * and walking by the kilometre.
 */
@ConfigurationProperties(prefix = "work-exp")
data class WorkExpConfig(
  /**
   * The share of a fighter's rate a master who does nothing but craft, build or survey reaches. Below 1: walking and
   * gathering the materials are not work.
   */
  val pace: Double = 0.75,
  /** The same for gathering, which is lighter work than making something of it. */
  val gatheringPace: Double = 0.5,
  /** The effort one collected unit of a resource is worth: a herb, a crystal, a log off a felled tree. */
  val gatheringSecondsPerUnit: Double = 10.0,
  /** The effort one landed catch is worth: about the cast, the wait and the strike. */
  val fishingSecondsPerCatch: Double = 12.0,
  /** The most of a level one payout may be. */
  val payoutCapShare: Double = 0.35,
  /** How much effort may be banked while the master does not work, online or off. */
  val bankSeconds: Int = 3600,
  /** What a kilometre walked pays, the same at every level: a top-up for exploring, never a way to level. */
  val travelExpPerKm: Double = 3.0,
  /**
   * The fastest a master or bestia may cover ground between two odometer readings and still be walking, in metres
   * per second. Anything faster was a teleport, a warp or a respawn, and pays nothing.
   */
  val travelMaxMetresPerSecond: Double = 15.0,
) {
  init {
    require(pace > 0 && pace <= 1) { "work-exp.pace must be within (0, 1], was $pace" }
    require(gatheringPace > 0 && gatheringPace <= 1) { "work-exp.gathering-pace must be within (0, 1], was $gatheringPace" }
    require(gatheringSecondsPerUnit > 0) { "work-exp.gathering-seconds-per-unit must be positive, was $gatheringSecondsPerUnit" }
    require(fishingSecondsPerCatch > 0) { "work-exp.fishing-seconds-per-catch must be positive, was $fishingSecondsPerCatch" }
    require(payoutCapShare > 0 && payoutCapShare <= 1) { "work-exp.payout-cap-share must be within (0, 1], was $payoutCapShare" }
    require(bankSeconds > 0) { "work-exp.bank-seconds must be positive, was $bankSeconds" }
    require(travelExpPerKm >= 0) { "work-exp.travel-exp-per-km must not be negative, was $travelExpPerKm" }
    require(travelMaxMetresPerSecond > 0) { "work-exp.travel-max-metres-per-second must be positive, was $travelMaxMetresPerSecond" }
  }
}
