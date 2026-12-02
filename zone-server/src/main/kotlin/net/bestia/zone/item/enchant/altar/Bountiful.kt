package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.gear.ToolTerm
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/** Bountiful: a 1% chance a point of twice the logs, the catch or the dug-up goods, from the tool in hand. */
@Component
class Bountiful : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    if (slot != EquipmentSlot.RIGHT_HAND) return
    context.addToolTerm(ToolTerm.DOUBLE_YIELD_CHANCE, enchantment.strength)
  }
}
