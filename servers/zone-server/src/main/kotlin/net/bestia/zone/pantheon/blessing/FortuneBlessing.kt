package net.bestia.zone.pantheon.blessing

import net.bestia.zone.battle.status.StatusValueRecalcContext
import org.springframework.stereotype.Component

/** `status_effects.yml` id 336: trade, tricks, revelry and craft. Better bargains and luckier traps. */
@Component
class FortuneBlessing : PatronBlessing() {

  override fun grant(context: StatusValueRecalcContext, scale: Int) {
    context.shopSharePercent += 2 * scale
    context.catchChancePoints += 2 * scale
  }
}
