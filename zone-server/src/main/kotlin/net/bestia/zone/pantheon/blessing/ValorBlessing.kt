package net.bestia.zone.pantheon.blessing

import net.bestia.zone.battle.status.StatusValueRecalcContext
import org.springframework.stereotype.Component

/** `status_effects.yml` id 333: the war, the hunt and the sky. Harder and surer blows. */
@Component
class ValorBlessing : PatronBlessing() {

  override fun grant(context: StatusValueRecalcContext, scale: Int) {
    context.addAttack(atk = 5 * scale)
    context.addAccuracy(hit = 5 * scale)
  }
}
