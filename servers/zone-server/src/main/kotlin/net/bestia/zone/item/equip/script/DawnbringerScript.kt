package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.EssenceCast
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` dawnbringer: a landed blow may strike the foe with holy light. */
@Component
class DawnbringerScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.essenceCasts = context.essenceCasts + LIGHT
  }

  private companion object {
    val LIGHT = EssenceCast("M_HOLY_LIGHT", 5, EssenceCast.Trigger.STRIKES, EssenceCast.Spot.FOE)
  }
}
