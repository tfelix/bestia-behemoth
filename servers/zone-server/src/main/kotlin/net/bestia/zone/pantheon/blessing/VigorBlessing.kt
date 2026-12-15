package net.bestia.zone.pantheon.blessing

import net.bestia.zone.battle.status.StatusValueRecalcContext
import org.springframework.stereotype.Component

/** `status_effects.yml` id 334: healing, the harvest, the hearth and love. Health and breath come back faster. */
@Component
class VigorBlessing : PatronBlessing() {

  override fun grant(context: StatusValueRecalcContext, scale: Int) {
    context.addHpRegen(percent = 10 * scale)
    context.addStaminaRegen(percent = 10 * scale)
  }
}
