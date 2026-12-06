package net.bestia.zone.pantheon.blessing

import net.bestia.zone.battle.status.StatusValueRecalcContext
import org.springframework.stereotype.Component

/** `status_effects.yml` id 335: wisdom, fate, the moon and the night. Mana flows back and spells come quicker. */
@Component
class InsightBlessing : PatronBlessing() {

  override fun grant(context: StatusValueRecalcContext, scale: Int) {
    context.addManaRegen(percent = 10 * scale)
    context.addCastTimeReduction(3 * scale)
  }
}
