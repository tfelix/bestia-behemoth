package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` boots_of_the_seven_leagues: every step a little longer than it should be. */
@Component
class SevenLeaguesBootsScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.speed *= 1f + SPEED_PERCENT / 100f
  }

  private companion object {
    const val SPEED_PERCENT = 10
  }
}
