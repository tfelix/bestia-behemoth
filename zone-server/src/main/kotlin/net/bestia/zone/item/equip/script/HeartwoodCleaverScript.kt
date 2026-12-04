package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` heartwood_cleaver: a kill heals its wielder a little. */
@Component
class HeartwoodCleaverScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.killHealPercent += KILL_HEAL_PERCENT
  }

  private companion object {
    const val KILL_HEAL_PERCENT = 3
  }
}
