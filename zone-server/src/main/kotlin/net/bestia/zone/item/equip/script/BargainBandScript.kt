package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` band_of_a_thousand_bargains: better prices at every shop, and a little less joy in everything else. */
@Component
class BargainBandScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.shopSharePercent += SHOP_SHARE_PERCENT
    context.addExpGain(-EXP_COST_PERCENT)
  }

  private companion object {
    const val SHOP_SHARE_PERCENT = 4
    const val EXP_COST_PERCENT = 5
  }
}
