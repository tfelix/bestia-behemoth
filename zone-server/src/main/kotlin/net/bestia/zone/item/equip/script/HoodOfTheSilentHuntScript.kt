package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` hood_of_the_silent_hunt: wild creatures notice the wearer later. */
@Component
class HoodOfTheSilentHuntScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.noticeRangeCutPercent += NOTICE_CUT_PERCENT
  }

  private companion object {
    const val NOTICE_CUT_PERCENT = 25
  }
}
