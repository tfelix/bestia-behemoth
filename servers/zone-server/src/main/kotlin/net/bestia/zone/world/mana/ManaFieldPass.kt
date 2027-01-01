package net.bestia.zone.world.mana

import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component

/**
 * One step of the field and its tiers. Works on a copy, off the tick: a world full of tiles takes most of a tick's
 * time. Never run two at once.
 */
@Component
class ManaFieldPass(
  private val field: ManaField,
  private val ground: ManaFieldRule.Ground,
  private val wounds: WoundSources,
  private val tiers: ManaTiers,
  config: ManaFieldConfig,
  clock: BestiaClock,
  private val share: ManaFieldShare = ManaFieldShare.ALONE,
) {

  private val rule = ManaFieldRule(config, realSecondsPerBestiaDay = SECONDS_PER_DAY / clock.speedFactor)

  private val tierRule = ManaTierRule(dwellSeconds = config.tierDwellBestiaHours * SECONDS_PER_HOUR / clock.speedFactor)

  /** @return the cells that moved to another tier */
  fun run(seconds: Double): List<ManaTiers.Change> {
    if (share.keepsField()) {
      val before = field.copyOfTiles()
      val stepped = ManaField()
      before.forEach { (key, tile) -> stepped.restore(key, tile.copyOf()) }

      wounds.pour(stepped, seconds)
      rule.step(stepped, ground, seconds)
      field.applyStep(before, stepped)
    }
    val settled = tiers.update(tierRule, seconds)
    share.exchange()

    return settled
  }

  private companion object {
    const val SECONDS_PER_DAY = 86_400.0
    const val SECONDS_PER_HOUR = 3_600.0
  }
}
