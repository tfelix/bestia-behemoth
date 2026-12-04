package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.GearBacklash
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` onyx_ring: it sharpens the eye for a weak spot, and now and then swallows the light around it. */
@Component
class OnyxRingScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.addAccuracy(crit = CRIT)
    context.addBacklash(DARK)
  }

  private companion object {
    const val CRIT = 2
    val DARK = GearBacklash(10, GearBacklash.Bite.Status(StatusEffectId.BLIND, 2.0))
  }
}
