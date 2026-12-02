package net.bestia.zone.blackboard

/** The board's fee, rounded up to a whole coin and never less than one, like every fee in the game. */
object BlackboardFees {

  fun feeFor(pay: Long, percent: Int): Long {
    return maxOf(1L, (pay * percent + 99) / 100)
  }

  /** What an accepter pledges, so that walking away from a job is never the cheap way out. */
  fun collateralFor(subjectLevel: Int, reward: Long, config: BlackboardConfig): Long {
    val byLevel = config.collateralPerLevel * subjectLevel.coerceAtLeast(1)
    val byReward = (reward * config.collateralRewardPercent + 99) / 100

    return maxOf(byLevel, byReward)
  }
}
