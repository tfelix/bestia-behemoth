package net.bestia.zone.battle.status.scripts

import net.bestia.zone.battle.status.StatusEffectScript
import org.springframework.stereotype.Component

/**
 * `status_effects.yml` id 326 (`COMMISSION_WEARINESS`): the level is the number of commissions that paid EXP in the
 * last 24 real hours. The board applies it with the time until the oldest of them stops counting.
 */
@Component
class CommissionWeariness : StatusEffectScript {

  override val isCancellable: Boolean = false

  override fun durationSeconds(level: Int): Double {
    return 24 * 60 * 60.0
  }
}
