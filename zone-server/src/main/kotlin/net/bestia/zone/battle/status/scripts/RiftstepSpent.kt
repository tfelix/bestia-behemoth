package net.bestia.zone.battle.status.scripts

import net.bestia.zone.battle.status.StackBehavior
import net.bestia.zone.battle.status.StatusEffectScript
import org.springframework.stereotype.Component

/** `RIFTSTEP_SPENT`: a Riftstep blinked its wearer away from a dodged blow; the next dodge stays put until it ends. */
@Component
class RiftstepSpent : StatusEffectScript {

  override val stackBehavior: StackBehavior = StackBehavior.IGNORE_IF_PRESENT

  override val isCancellable: Boolean = false

  /** A minute is not worth keeping over a relog. */
  override val isPersisted: Boolean = false

  /** Set from the wearer's `riftstepCooldownSeconds` when it is applied; this is only the fallback. */
  override fun durationSeconds(level: Int): Double {
    return 60.0
  }
}
