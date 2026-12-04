package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.GearBacklash
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` runeblade: its runes lend the blow their anger, and now and then cloud the wielder's mind. */
@Component
class RunebladeScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.addPercent(attack = ATTACK_PERCENT)
    context.addBacklash(RAGE)
  }

  private companion object {
    const val ATTACK_PERCENT = 15
    val RAGE = GearBacklash(15, GearBacklash.Bite.Status(StatusEffectId.CONFUSED, 2.0))
  }
}
