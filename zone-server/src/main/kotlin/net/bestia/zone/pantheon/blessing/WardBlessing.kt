package net.bestia.zone.pantheon.blessing

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.status.StatusValueRecalcContext
import org.springframework.stereotype.Component

/** `status_effects.yml` id 337: death, the sun, the sea and justice. Guarded against the dark and the dead. */
@Component
class WardBlessing : PatronBlessing() {

  override fun grant(context: StatusValueRecalcContext, scale: Int) {
    context.addElementResistance(Element.SHADOW, 5 * scale)
    context.addElementResistance(Element.UNDEAD, 5 * scale)
    context.addMaxPools(hpPercent = 3 * scale)
  }
}
