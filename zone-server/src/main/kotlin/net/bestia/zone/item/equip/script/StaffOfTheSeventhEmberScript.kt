package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.EssenceCast
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` staff_of_the_seventh_ember: whoever strikes its bearer in melee may catch a fire bolt back. */
@Component
class StaffOfTheSeventhEmberScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.essenceCasts = context.essenceCasts + EMBER
  }

  private companion object {
    val EMBER = EssenceCast("M_FIREBOLT", 5, EssenceCast.Trigger.STRUCK_IN_MELEE, EssenceCast.Spot.FOE)
  }
}
