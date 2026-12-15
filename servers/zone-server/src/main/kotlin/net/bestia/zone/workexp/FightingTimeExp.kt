package net.bestia.zone.workexp

import net.bestia.zone.battle.ecs.level.LevelUpExperienceCalculator
import org.springframework.stereotype.Component
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * EXP for work that is not a kill, priced as time spent fighting at a level. So the same minutes are worth the same
 * at every level, and no task pays more than a share of the level it is done at.
 */
@Component
class FightingTimeExp(
  private val levels: LevelUpExperienceCalculator = LevelUpExperienceCalculator(),
) {

  fun expFor(level: Int, fightingSeconds: Double, maxLevelShare: Double): Int {
    val fought = fightingSeconds * levels.fighterRate(level)

    return min(fought, maxLevelShare * levels.getRequiredExperience(level)).roundToInt()
  }
}
