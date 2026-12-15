package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.GearBacklash
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` veinsplitter: it splits stone and bone alike, and a little of itself with every hard blow. */
@Component
class VeinsplitterScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.addPercent(attack = ATTACK_PERCENT)
    context.addBacklash(CHIP)
  }

  private companion object {
    const val ATTACK_PERCENT = 15
    val CHIP = GearBacklash(20, GearBacklash.Bite.WeaponWear(5))
  }
}
