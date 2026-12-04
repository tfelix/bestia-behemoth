package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` miners_lamp_helm: the lamp on its brow glows around the wearer in the dark. */
@Component
class MinersLampHelmScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.glowMetres = maxOf(context.glowMetres, GLOW_METRES)
  }

  private companion object {
    const val GLOW_METRES = 6
  }
}
