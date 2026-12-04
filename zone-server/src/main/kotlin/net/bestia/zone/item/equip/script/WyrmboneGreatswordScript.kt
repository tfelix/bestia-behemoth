package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.status.GearBacklash
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` wyrmbone_greatsword: still warm, it cuts with fire, and now and then burns the hand that holds it. */
@Component
class WyrmboneGreatswordScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.weaponElement = Element.FIRE
    context.addPercent(attack = ATTACK_PERCENT)
    context.addBacklash(BURN)
  }

  private companion object {
    const val ATTACK_PERCENT = 10
    val BURN = GearBacklash(20, GearBacklash.Bite.Status(StatusEffectId.BURNING, 3.0))
  }
}
