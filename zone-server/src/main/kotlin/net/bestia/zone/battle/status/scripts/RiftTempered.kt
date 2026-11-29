package net.bestia.zone.battle.status.scripts

import net.bestia.zone.battle.status.StackBehavior
import net.bestia.zone.battle.status.StatusEffectScript
import org.springframework.stereotype.Component

/**
 * `status_effects.yml` id 315 (`RIFT_TEMPERED`): a Temper's hold on a rift gate. It carries the ritual's Potency,
 * so a Dispel has to beat that to lift it. The rift keeps the time it ends, see `RiftTempers`.
 */
@Component
class RiftTempered : StatusEffectScript {

  override val stackBehavior: StackBehavior = StackBehavior.REFRESH_DURATION

  override val isPersisted: Boolean = false

  override fun durationSeconds(level: Int): Double {
    return HOLD_SECONDS
  }

  companion object {
    const val HOLD_SECONDS = 8 * 3600.0
  }
}
